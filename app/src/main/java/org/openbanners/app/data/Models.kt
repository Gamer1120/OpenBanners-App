package org.openbanners.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** One banner as /bnrs lists it (no missions). */
@Serializable
data class BannerSummary(
    val id: String,
    val title: String? = null,
    val formattedAddress: String? = null,
    val lengthMeters: Long? = null,
    val numberOfMissions: Int = 0,
    val numberOfDisabledMissions: Int = 0,
    val numberOfSubmittedMissions: Int = 0,
    val picture: String? = null,
    val startLatitude: Double? = null,
    val startLongitude: Double? = null,
    val startPlaceId: String? = null,
    val width: Int? = null,
    val listType: String? = null,
    val type: String? = null,
    val warning: String? = null,
    val plannedOfflineDate: String? = null,
    val eventStartDate: String? = null,
    val eventEndDate: String? = null,
)

/** /bnrs/<id>: the banner with its missions (keyed "0", "1", … in banner order). */
@Serializable
data class BannerDetail(
    val id: String,
    val title: String? = null,
    val description: String? = null,
    val formattedAddress: String? = null,
    val lengthMeters: Long? = null,
    val numberOfMissions: Int = 0,
    val numberOfDisabledMissions: Int = 0,
    val numberOfSubmittedMissions: Int = 0,
    val picture: String? = null,
    val startLatitude: Double? = null,
    val startLongitude: Double? = null,
    val startPlaceId: String? = null,
    val width: Int? = null,
    val type: String? = null,
    val owner: Boolean = false,
    val listType: String? = null,
    val warning: String? = null,
    val plannedOfflineDate: String? = null,
    val eventStartDate: String? = null,
    val eventEndDate: String? = null,
    val missions: Map<String, Mission> = emptyMap(),
) {
    /** Each ordered mission's position in the banner (gaps are filler slots without a mission). */
    val missionSlots: List<Int>
        get() = missions.keys.mapNotNull { it.toIntOrNull() }.sorted()

    /** Missions in banner order (the map keys are their positions). */
    val orderedMissions: List<Mission>
        get() = missions.entries.sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }.map { it.value }

    fun toSummary() = BannerSummary(
        id = id, title = title, formattedAddress = formattedAddress, lengthMeters = lengthMeters,
        numberOfMissions = numberOfMissions, numberOfDisabledMissions = numberOfDisabledMissions,
        numberOfSubmittedMissions = numberOfSubmittedMissions, picture = picture, startLatitude = startLatitude,
        startLongitude = startLongitude, startPlaceId = startPlaceId, width = width, listType = listType, type = type,
        warning = warning, plannedOfflineDate = plannedOfflineDate, eventStartDate = eventStartDate, eventEndDate = eventEndDate,
    )
}

@Serializable
data class Mission(
    val id: String? = null,
    val title: String? = null,
    val description: String? = null,
    val picture: String? = null,
    val type: String? = null,
    val status: String? = null,
    val lengthMeters: Long? = null,
    val averageDurationMilliseconds: Long? = null,
    val latestUpdateStatus: String? = null,
    val author: Author? = null,
    val steps: List<Step> = emptyList(),
) {
    @Serializable
    data class Author(val name: String? = null, val faction: String? = null)

    val isOffline: Boolean get() = status != null && status != "published"
}

@Serializable
data class Step(
    val objective: String? = null,
    val poi: Poi? = null,
) {
    val isPassphrase: Boolean get() = objective == "enterPassphrase"
}

@Serializable
data class Poi(
    val id: String? = null,
    val title: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val picture: String? = null,
    val type: String? = null,
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null && type != "unavailable"
}

@Serializable
data class Place(
    val id: String,
    val longName: String? = null,
    val shortName: String? = null,
    val formattedAddress: String? = null,
    val numberOfBanners: Int = 0,
    val type: String? = null,
    val boundaryMinLatitude: Double? = null,
    val boundaryMaxLatitude: Double? = null,
    val boundaryMinLongitude: Double? = null,
    val boundaryMaxLongitude: Double? = null,
    /** The place this one lies in (city → province → country), as /places/{id} returns it. */
    val parentPlace: Place? = null,
) {
    val name: String get() = longName ?: shortName ?: formattedAddress ?: id

    fun contains(lat: Double, lng: Double): Boolean {
        val a = boundaryMinLatitude ?: return false; val b = boundaryMaxLatitude ?: return false
        val c = boundaryMinLongitude ?: return false; val d = boundaryMaxLongitude ?: return false
        return lat in a..b && lng in c..d
    }
}

/**
 * Every place above this one, the country first (website BrowsingPage getPlaceTrail). Michael 2027-01-02:
 * "When I click on a location I always want to be able to go to higher level locations."
 */
fun Place.ancestors(): List<Place> = generateSequence(parentPlace) { it.parentPlace }.take(8).toList().asReversed()

/**
 * Breadcrumb labels for [trail] (+ [current]): levels sharing a name get their kind added, e.g. Groningen (Province)
 * › Groningen (Municipality) › Groningen (City), instead of being dropped (website BrowsingPage getCrumbLabels).
 */
fun crumbLabels(trail: List<Place>, current: Place?, kind: (Place) -> String?): List<String> =
    labelsWithKind(if (current != null) trail + current else trail, { it.name }, kind)

/** [crumbLabels] for any list of places, e.g. Search's place chips (den haag: The Hague (City), The Hague (Municipality)). */
fun labelsWithKind(places: List<Place>, name: (Place) -> String, kind: (Place) -> String?): List<String> {
    val names = places.map(name)
    return places.mapIndexed { i, p ->
        val k = kind(p)
        if (!k.isNullOrEmpty() && names.withIndex().any { (j, n) -> j != i && n == names[i] }) "${names[i]} ($k)" else names[i]
    }
}

/** Country / province (or region) / city above a place (website cityPlace.js getPlaceHierarchy). */
data class PlaceChain(val country: Place?, val region: Place?, val city: Place?) {
    companion object {
        val EMPTY = PlaceChain(null, null, null)
        fun of(place: Place): PlaceChain {
            val chain = generateSequence(place) { it.parentPlace }.take(10).toList()
            val city = chain.firstOrNull { it.type == "locality" }
            val country = chain.firstOrNull { it.type == "country" } ?: chain.lastOrNull()
            val region = chain.firstOrNull { it.type == "administrative_area_level_1" } ?: chain.firstOrNull { it !== city && it !== country }
            return PlaceChain(country, region?.takeIf { it !== country }, city)
        }
    }
}

@Serializable
data class BannergressUser(val agent: Agent? = null) {
    @Serializable
    data class Agent(val name: String? = null)
}

@Serializable
data class TokenResponse(
    val access_token: String,
    val refresh_token: String? = null,
    val expires_in: Long? = null,
    val refresh_expires_in: Long? = null,
    val id_token: String? = null,
)

/** Answer list of the OpenBanners passphrase service (/_openbanners/passphrases/v1/banners/<id>). */
@Serializable
data class PassphraseListing(
    val bannerId: String? = null,
    val blocked: JsonElement? = null,
    val pendingDays: Int = 30,
    val viewer: Viewer? = null,
    val answers: List<PassphraseAnswer> = emptyList(),
    /** Who confirmed the current live answers ("Were these passphrases correct?" Yes); null from older servers. */
    val confirmations: Confirmations? = null,
) {
    @Serializable
    data class Viewer(val agent: String? = null, val isAuthor: Boolean = false)

    /**
     * answerSet: hash of the live answers (null without any); agents: confirmations by non-authors; others: those of
     * them who didn't add any of the answers (what the medal counts); author: a verified author confirmed them or wrote
     * them all; level: "none" | "bronze" | "silver" | "gold" (null from older servers); mine: only when signed in.
     */
    @Serializable
    data class Confirmations(
        val answerSet: String? = null,
        val agents: Int = 0,
        val others: Int? = null,
        val author: Boolean = false,
        val level: String? = null,
        val mine: Boolean = false,
    )

    val isBlocked: Boolean get() = blocked != null && blocked.toString() != "null"

    fun answersFor(missionId: String?, stepIndex: Int): List<PassphraseAnswer> =
        answers.filter { it.missionId == missionId && it.stepIndex == stepIndex }
}

@Serializable
data class PassphraseAnswer(
    val id: Long,
    val missionId: String? = null,
    val missionIndex: Int = 0,
    val stepIndex: Int = 0,
    val poiId: String? = null,
    val kind: String? = null,
    val source: String? = null,
    val status: String? = null,
    val answer: String? = null,
    val submittedAt: String? = null,
    val visibleAt: String? = null,
    val confirms: Int = 0,
    val wrongs: Int = 0,
    val myVote: String? = null,
    val mine: Boolean = false,
    val reviewed: Boolean = false,
    val withdrawable: Boolean = false,
) {
    val isLive: Boolean get() = status == "live"
}

@Serializable
data class NoteResponse(val note: Note? = null) {
    @Serializable
    data class Note(val text: String = "", val updatedAt: String? = null)
}

/** Bannergress list types, same names the API uses. */
enum class ListType(val api: String) {
    TODO("todo"), DONE("done"), HIDDEN("blacklist"), NONE("none");

    companion object {
        fun fromApi(value: String?): ListType? = when (value) {
            "todo" -> TODO
            "done" -> DONE
            "blacklist", "hide" -> HIDDEN
            "none" -> NONE
            else -> null
        }
    }
}

val ApiJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}
