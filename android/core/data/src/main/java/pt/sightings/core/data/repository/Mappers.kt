package pt.sightings.core.data.repository

import pt.sightings.core.data.local.SightingEntity
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.Comment
import pt.sightings.core.data.model.Engagement
import pt.sightings.core.data.model.ReportReason
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.data.model.User
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.network.CommentDto
import pt.sightings.core.data.network.EngagementDto
import pt.sightings.core.data.network.SightingDto
import pt.sightings.core.data.network.UserDto
import pt.sightings.core.data.network.UserSummaryDto
import java.time.OffsetDateTime

internal fun SightingDto.toEntity(baseUrl: String) = SightingEntity(
    id = id,
    authorId = authorId,
    authorUsername = authorUsername,
    title = title,
    description = description,
    category = category,
    source = source,
    photoUrl = absoluteUrl(baseUrl, photoUrl),
    thumbUrl = absoluteUrl(baseUrl, thumbUrl),
    latitude = latitude,
    longitude = longitude,
    headingDeg = headingDeg,
    lightLux = lightLux,
    pressureHpa = pressureHpa,
    takenAt = parseInstant(takenAt),
    createdAt = parseInstant(createdAt),
    viewCount = viewCount,
    commentCount = commentCount,
    likeCount = likeCount,
    ratingCount = ratingCount,
    ratingAvg = ratingAvg,
    popularity = popularity,
    audioUrl = audioUrl?.let { absoluteUrl(baseUrl, it) },
)

internal fun SightingEntity.toDomain() = Sighting(
    id = id,
    authorId = authorId,
    authorUsername = authorUsername,
    title = title,
    description = description,
    category = Category.fromCode(category),
    source = if (source == SightingSource.IMPORTED.name) SightingSource.IMPORTED else SightingSource.LIVE,
    photoUrl = photoUrl,
    thumbUrl = thumbUrl,
    latitude = latitude,
    longitude = longitude,
    headingDeg = headingDeg,
    lightLux = lightLux,
    pressureHpa = pressureHpa,
    takenAtMillis = takenAt,
    createdAtMillis = createdAt,
    viewCount = viewCount,
    commentCount = commentCount,
    likeCount = likeCount,
    ratingCount = ratingCount,
    ratingAvg = ratingAvg,
    popularity = popularity,
    audioUrl = audioUrl,
)

internal fun UserDto.toDomain() = User(
    id = id,
    username = username,
    bio = bio,
    interests = interests.map(Category::fromCode),
    followersCount = followersCount,
    followingCount = followingCount,
    isFollowing = isFollowing,
)

/** The API returns media paths like /media/abc.jpg; Coil needs the full URL. */
internal fun absoluteUrl(baseUrl: String, path: String): String =
    if (path.startsWith("http")) path else baseUrl.trimEnd('/') + "/" + path.trimStart('/')

/** Accepts both "...Z" and "...+00:00" (java.time is available from API 26). */
internal fun parseInstant(value: String): Long =
    runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrDefault(0L)

internal fun EngagementDto.toDomain() = Engagement(
    commentCount = commentCount,
    likeCount = likeCount,
    ratingCount = ratingCount,
    ratingAvg = ratingAvg,
    myRating = myRating,
    likedByMe = likedByMe,
    reportCounts = reportCounts.mapNotNull { (reason, count) -> ReportReason.from(reason)?.let { it to count } }.toMap(),
    myReport = myReport?.let(ReportReason::from),
)

internal fun CommentDto.toDomain() = Comment(
    id = id,
    authorId = authorId,
    authorUsername = authorUsername,
    text = text,
    createdAtMillis = parseInstant(createdAt),
)

internal fun UserSummaryDto.toDomain() = UserSummary(id = id, username = username, bio = bio)
