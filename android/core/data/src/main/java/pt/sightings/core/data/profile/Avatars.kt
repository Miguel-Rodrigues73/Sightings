package pt.sightings.core.data.profile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pt.sightings.core.data.BuildConfig

/**
 * Where profile photos live. Every user's photo is at /api/users/<id>/avatar (404 = no photo,
 * the app shows initials), so any screen that knows a user id can show it.
 *
 * [version] is part of the URL: it changes when you set or remove your photo (and on each app
 * start), so image caches load the new one instead of the old copy.
 */
object Avatars {
    private val _version = MutableStateFlow(System.currentTimeMillis())
    val version: StateFlow<Long> = _version.asStateFlow()

    fun url(userId: Long, version: Long = this.version.value): String =
        "${BuildConfig.BASE_URL}api/users/$userId/avatar?v=$version"

    internal fun changed() {
        _version.value = System.currentTimeMillis()
    }
}
