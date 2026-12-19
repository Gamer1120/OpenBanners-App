package org.openbanners.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Your country / province / city (website useScopePlaces): the place buttons on the Banners start page and the
 * shortcuts in the Banner Together launcher, from one source so both show the same places.
 * With a location: the locality of the nearest banners' start places that contains you ([PlaceStore.chainAt]);
 * without one: the city you browsed last.
 */
class YourPlaces(private val places: PlaceStore, private val settings: AppSettings) {
    /** null until loaded once. */
    val chain = MutableStateFlow<PlaceChain?>(null)
    private var loadedFor: Any? = null

    /**
     * Loads the places for [here] (else the last city) unless they're loaded for it already. [nearest]: the start
     * place IDs of the banners closest to [here]; nothing happens while that's still empty.
     */
    suspend fun load(here: Pair<Double, Double>?, nearest: suspend (Pair<Double, Double>) -> List<String?>) {
        val city = settings.city.value
        val key: Any = here ?: city?.id ?: return
        if (key == loadedFor) return
        val ids = if (here != null) {
            try { nearest(here) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                .takeIf { it.isNotEmpty() } ?: return
        } else emptyList()
        loadedFor = key
        chain.value = try {
            if (here != null) places.chainAt(here.first, here.second, ids)
            else places.withParents(city!!.id)?.let { PlaceChain.of(it) }
        } catch (e: CancellationException) {
            loadedFor = null
            throw e
        } catch (e: Exception) {
            null
        } ?: PlaceChain.EMPTY
    }
}
