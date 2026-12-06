package pt.sightings.core.ui

import androidx.annotation.StringRes
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.SortOrder

/** Domain values -> user-facing text. Kept here so ViewModels stay free of strings and Context. */

@StringRes
fun Category.labelRes(): Int = when (this) {
    Category.BIRD -> R.string.category_bird
    Category.PLANT -> R.string.category_plant
    Category.INSECT -> R.string.category_insect
    Category.FUNGI -> R.string.category_fungi
    Category.MAMMAL -> R.string.category_mammal
    Category.HERP -> R.string.category_herp
    Category.OTHER -> R.string.category_other
}

@StringRes
fun SortOrder.labelRes(): Int = when (this) {
    SortOrder.RECENT -> R.string.sort_recent
    SortOrder.POPULAR -> R.string.sort_popular
    SortOrder.RATING -> R.string.sort_rating
    SortOrder.VIEWS -> R.string.sort_views
    SortOrder.INTERACTIONS -> R.string.sort_interactions
    SortOrder.NEARBY -> R.string.sort_nearby
}

@StringRes
fun ErrorKind.messageRes(): Int = when (this) {
    ErrorKind.NETWORK -> R.string.error_network
    ErrorKind.SERVICE_UNAVAILABLE -> R.string.error_service_unavailable
    ErrorKind.UNAUTHORIZED -> R.string.error_unauthorized
    ErrorKind.FORBIDDEN -> R.string.error_forbidden
    ErrorKind.NOT_FOUND -> R.string.error_not_found
    ErrorKind.CONFLICT -> R.string.error_conflict
    ErrorKind.INVALID -> R.string.error_invalid
    ErrorKind.SERVER, ErrorKind.UNKNOWN -> R.string.error_server
}
