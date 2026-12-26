package com.lockcanvas.app.modes

import com.lockcanvas.app.ui.guide.QuietSchedule
import java.time.ZonedDateTime

internal enum class Registration {
    EMPTY, NO_ACCESS, UNREADABLE, MISSING, MULTIPLE, OTHER_ID, LEGACY, PENDING, CHANGED, ENABLED, DISABLED
}

internal enum class ActivityState { ACTIVE, INACTIVE, UNKNOWN }

internal fun registration(
    saved: Boolean, id: String?, pending: Boolean, candidates: List<String>,
    enabled: Boolean, matches: Boolean,
): Registration = when {
    candidates.isEmpty() -> if (saved || id != null || pending) Registration.MISSING else Registration.EMPTY
    candidates.size > 1 -> Registration.MULTIPLE
    id != null && candidates.single() != id -> Registration.OTHER_ID
    pending -> Registration.PENDING
    !saved || !matches -> Registration.CHANGED
    id == null -> Registration.LEGACY
    enabled -> Registration.ENABLED
    else -> Registration.DISABLED
}

internal enum class Request { START, STOP, NONE }

// Only a newly confirmed action or the current start alarm for this particular
// window may start a rule. Reboot, package replacement and clock changes never do.
internal fun decide(
    registration: Registration, activity: ActivityState, inside: Boolean, confirmed: Boolean,
    dueStart: Boolean, releaseScheduled: Boolean,
): Request = when {
    (!inside || !releaseScheduled) && activity == ActivityState.ACTIVE && registration in
        setOf(Registration.ENABLED, Registration.LEGACY, Registration.PENDING) -> Request.STOP
    // Newly created rules can have no condition yet. The user's explicit
    // confirmation can initialize them as inactive before their first window.
    registration == Registration.ENABLED && confirmed && !inside && activity == ActivityState.UNKNOWN -> Request.STOP
    registration != Registration.ENABLED || !inside || !releaseScheduled -> Request.NONE
    activity == ActivityState.ACTIVE -> Request.NONE
    confirmed || (dueStart && activity == ActivityState.INACTIVE) -> Request.START
    else -> Request.NONE
}

internal fun QuietSchedule.windowDate(now: ZonedDateTime) =
    if (overnight && now.toLocalTime() < end) now.toLocalDate().minusDays(1) else now.toLocalDate()

internal fun QuietSchedule.startDue(now: ZonedDateTime, due: Long, lastWindow: String?): Boolean {
    if (!includes(now.toLocalTime()) || due > now.toInstant().toEpochMilli()) return false
    val date = windowDate(now)
    return date.toString() != lastWindow && boundary(date, start, now.zone)
        .withEarlierOffsetAtOverlap().toInstant().toEpochMilli() == due
}
