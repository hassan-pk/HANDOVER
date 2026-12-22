package com.handover.core.data.sync

import kotlinx.coroutines.flow.Flow

/** Assets and handovers with something this device still has to tell the server. A record counts once. */
data class UnsentWork(
    /** Saved here and waiting to be sent. */
    val waiting: Int = 0,
    /** Not accepted; needs the user. */
    val refused: Int = 0,
    /** How many of [refused] the server did not refuse: they failed for a reason that is not known, and can be sent again as they are. */
    val unexplained: Int = 0,
) {
    val isEmpty: Boolean get() = waiting == 0 && refused == 0
}

interface UnsentWorkRepository {
    /** In the active organization. */
    fun observe(): Flow<UnsentWork>

    /** In every organization on this device: what signing out would delete. */
    fun observeAll(): Flow<UnsentWork>
}
