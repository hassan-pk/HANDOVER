package com.handover.core.data.activity

import com.handover.core.common.result.Outcome
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import com.handover.core.model.DashboardSummary
import kotlinx.coroutines.flow.Flow

/**
 * The Home dashboard, the Activity feed and in-app notifications of the active organization.
 *
 * `dashboard_summary` and `my_activity` are server reads (online only); their last answer is kept
 * in Room so the screens still show something, with its time, while offline. Every completed sync
 * fetches the dashboard again, so it follows what was sent and a switch of the organization. Notifications are
 * pulled with the handovers and marked read locally first, then on the server through the outbox.
 */
interface ActivityRepository {

    /** The last dashboard fetched for the active organization; null before the first fetch. */
    fun observeDashboard(): Flow<DashboardSummary?>

    suspend fun refreshDashboard(): Outcome<Unit>

    /** The last activity feed fetched; null before the first fetch. */
    fun observeActivity(): Flow<ActivityFeed?>

    suspend fun refreshActivity(): Outcome<Unit>

    fun observeNotifications(): Flow<List<AppNotification>>

    fun observeUnreadCount(): Flow<Int>

    suspend fun markRead(ids: List<String>)

    /** Marks the notifications about one handover read (it was opened). */
    suspend fun markReadForHandover(handoverId: String)
}
