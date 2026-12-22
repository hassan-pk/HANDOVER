package com.handover.core.data.sync

import kotlinx.coroutines.flow.Flow

/** What this device still has to tell the server, in the active organization. */
data class UnsentWork(
    /** Saved here and waiting to be sent. */
    val waiting: Int = 0,
    /** Refused by the server; needs the user. */
    val refused: Int = 0,
) {
    val isEmpty: Boolean get() = waiting == 0 && refused == 0
}

interface UnsentWorkRepository {
    fun observe(): Flow<UnsentWork>
}
