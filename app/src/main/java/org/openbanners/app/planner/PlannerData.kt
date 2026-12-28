package org.openbanners.app.planner

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import org.openbanners.app.AppContainer
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.i18n.t
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The plan endpoints of the passphrase service (/_openbanners/passphrases/v1/plans), as src/missionPlans.js calls them. */
class PlannerApi(private val api: OpenBannersApi) {
    /** Needs a Bannergress sign-in. */
    suspend fun create(bannerIds: List<String>, title: String?): Plan {
        val body = buildJsonObject {
            putJsonArray("banners") { bannerIds.forEach { add(it) } }
            title?.let { put("title", it) }
        }.toString()
        return Plan.parse(api.call("/plans", "POST", body))
    }

    /** Edit or read-only id; no sign-in. */
    suspend fun get(planId: String): Plan = Plan.parse(api.call(path(planId), authenticate = false))

    /** Anyone with the edit link; no sign-in. Returns the plan with everyone's changes. */
    suspend fun edit(planId: String, ops: List<PlanOp>): Plan =
        Plan.parse(api.call(path(planId), "POST", PlanOp.body(ops), authenticate = false))

    /** Only the maker (signed in), with the edit link's id. */
    suspend fun delete(planId: String) {
        api.call(path(planId), "DELETE")
    }

    private fun path(planId: String) = "/plans/" + BannerLinks.encodeSegment(planId)
}

/**
 * Plans you made or opened, newest first, in the website's format [{id,title,missions,readOnly,openedAt}]
 * (at most 20). Settings sync reads/writes the raw JSON and sets [onChanged], which is called after the
 * planner's own changes (not after [write]).
 */
object RecentPlans {
    private const val FILE = "planner"
    private const val KEY = "recentPlans"

    @Volatile
    var onChanged: (() -> Unit)? = null

    private val _changes = MutableStateFlow(0)
    /** Bumped on every change (own or from [write]); the start screen re-reads on it. */
    val changes: StateFlow<Int> = _changes

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(context: Context): String? = prefs(context).getString(KEY, null)

    fun write(context: Context, json: String?) {
        prefs(context).edit().apply { if (json == null) remove(KEY) else putString(KEY, json) }.apply()
        _changes.value++
    }

    fun entries(context: Context): List<RecentPlan> = RecentPlanList.entries(read(context))

    /**
     * Puts the plan first. [touch] = opened just now (new openedAt); otherwise only rewritten when what the
     * list shows changed, so following a plan every 10 s doesn't rewrite (and sync) it every time.
     */
    fun remember(context: Context, plan: Plan, touch: Boolean) {
        val current = read(context)
        if (!touch) {
            val first = RecentPlanList.entries(current).firstOrNull()
            if (first != null && first.id == plan.id && first.title == plan.title && first.missions == plan.items.size && first.readOnly == plan.readOnly) return
        }
        save(context, RecentPlanList.remember(current, plan, System.currentTimeMillis()))
    }

    fun forget(context: Context, planId: String) = save(context, RecentPlanList.forget(read(context), planId))

    /** Puts back a list read before [forget] (the start screen's Undo). */
    fun restore(context: Context, json: String?) {
        if (json == null) write(context, null) else save(context, json)
    }

    private fun save(context: Context, json: String) {
        prefs(context).edit().putString(KEY, json).apply()
        _changes.value++
        onChanged?.invoke()
    }
}

/** "“{title}” was deleted." on the start screen after deleting a plan. */
object PlannerEvents {
    val deletedTitle = MutableStateFlow<String?>(null)
}

private fun Throwable.userMessage(): String =
    if (this is ApiException) message ?: t("Couldn't reach the passphrase service.") else t("Couldn't reach the passphrase service.")

class PlannerStartViewModel(private val c: AppContainer) : ViewModel() {
    sealed interface Active {
        data object Loading : Active
        data class Ready(val banners: List<BannerSummary>) : Active
        data object Error : Active
    }

    val active = MutableStateFlow<Active>(Active.Loading)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val api = PlannerApi(c.openBanners)

    init {
        viewModelScope.launch {
            active.value = try {
                Active.Ready(c.bannergress.activeEvents(Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Active.Error
            }
        }
    }

    fun create(banner: BannerSummary, onCreated: (String) -> Unit) {
        busy.value = true
        error.value = null
        viewModelScope.launch {
            try {
                val plan = api.create(listOf(banner.id), banner.title)
                busy.value = false
                onCreated(plan.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.userMessage()
                busy.value = false
            }
        }
    }
}

class PlanViewModel(private val c: AppContainer, private val app: Context, val planId: String) : ViewModel() {
    enum class Status { LOADING, READY, ERROR }
    data class Ui(val status: Status = Status.LOADING, val plan: Plan? = null, val error: String? = null)
    data class BannerEntry(val detail: BannerDetail? = null, val missions: List<PlanMission> = emptyList(), val error: String? = null)
    /** A change the server didn't take (e.g. offline): shown with Try again right away, not only at the top of the page. */
    data class FailedEdit(val ops: List<PlanOp>, val message: String, val id: Long = System.nanoTime())

    val ui = MutableStateFlow(Ui())
    val banners = MutableStateFlow<Map<String, BannerEntry>>(emptyMap())
    val message = MutableStateFlow<String?>(null)
    val deleting = MutableStateFlow(false)
    val failedEdit = MutableStateFlow<FailedEdit?>(null)
    /** The last plan the server sent: what's shown again when a change couldn't be saved. */
    private var confirmed: Plan? = null

    private val api = PlannerApi(c.openBanners)
    private var version = 0L
    private var remembered = false
    private val loadingBanners = mutableSetOf<String>()
    private var lastBannerIds: List<String> = emptyList()

    init {
        refresh()
    }

    /** Loads the plan (also every 10 s while the screen is open, to follow other people's edits). */
    fun refresh() {
        viewModelScope.launch {
            try {
                accept(api.get(planId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version == 0L && ui.value.plan == null) ui.value = Ui(Status.ERROR, null, e.userMessage())
            }
        }
    }

    private fun accept(plan: Plan) {
        if (plan.version >= version) {
            version = plan.version
            confirmed = plan
            ui.value = Ui(Status.READY, plan, null)
            RecentPlans.remember(app, plan, touch = !remembered)
            remembered = true
            loadBanners(plan.banners)
        }
    }

    /** Shown at once; the server's answer (with everyone's changes) replaces it. */
    fun run(ops: List<PlanOp>) {
        if (ops.isEmpty()) return
        message.value = null
        failedEdit.value = null
        val current = ui.value.plan ?: return
        val local = applyOps(current, ops)
        ui.value = ui.value.copy(plan = local)
        loadBanners(local.banners)
        viewModelScope.launch {
            try {
                accept(api.edit(planId, ops))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                try {
                    val fresh = api.get(planId)
                    version = 0
                    accept(fresh)
                } catch (e2: CancellationException) {
                    throw e2
                } catch (_: Exception) {
                    // Offline: undo the change on screen now (a ticked box would otherwise stay ticked until the
                    // connection returns and then clear without a word).
                    confirmed?.let { ui.value = ui.value.copy(plan = it) }
                }
                failedEdit.value = FailedEdit(ops, t("This change wasn't saved: {reason}", "reason" to e.userMessage()))
            }
        }
    }

    fun delete(onDeleted: (String) -> Unit) {
        val plan = ui.value.plan ?: return
        deleting.value = true
        message.value = null
        viewModelScope.launch {
            try {
                api.delete(plan.id)
                RecentPlans.forget(app, plan.id)
                onDeleted(plan.title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deleting.value = false
                message.value = e.userMessage()
            }
        }
    }

    fun forgetMessage() { message.value = null }

    fun retryEdit(edit: FailedEdit) { if (failedEdit.value?.id == edit.id) run(edit.ops) }
    fun failedEditShown(edit: FailedEdit) { if (failedEdit.value?.id == edit.id) failedEdit.value = null }

    private fun loadBanners(ids: List<String>) {
        val retryErrors = ids != lastBannerIds
        lastBannerIds = ids
        for (id in ids) {
            val entry = banners.value[id]
            if (id in loadingBanners || (entry != null && (entry.error == null || !retryErrors))) continue
            loadingBanners += id
            viewModelScope.launch {
                val detail = try {
                    c.repo.fetchDetail(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runCatching { c.repo.cachedDetail(id) }.getOrNull()
                }
                loadingBanners -= id
                banners.value = banners.value + (id to if (detail != null) {
                    BannerEntry(detail, MissionPlans.missionsOf(detail))
                } else {
                    BannerEntry(error = t("Couldn't load this banner from Bannergress."))
                })
            }
        }
    }
}
