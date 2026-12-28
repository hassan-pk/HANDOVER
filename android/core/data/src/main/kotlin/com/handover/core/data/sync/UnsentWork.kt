package com.handover.core.data.sync

import kotlinx.coroutines.flow.Flow

/** Work that is only on this device: records the server does not have yet, and handovers not submitted. A record counts once. */
data class UnsentWork(
    /** Saved here and waiting to be sent. */
    val waiting: Int = 0,
    /** Not accepted; needs the user. */
    val refused: Int = 0,
    /** How many of [refused] the server did not refuse: they failed for a reason that is not known, and can be sent again as they are. */
    val unexplained: Int = 0,
    /** Handovers and answers that were begun and not submitted. Only [UnsentWorkRepository.observeAll] counts them. */
    val unfinished: Int = 0,
) {
    /** Records that never reached the server. */
    val records: Int get() = waiting + refused

    val isEmpty: Boolean get() = records == 0 && unfinished == 0
}

interface UnsentWorkRepository {
    /** Records in the active organization. */
    fun observe(): Flow<UnsentWork>

    /** In every organization on this device: what signing out would delete, unfinished handovers included. */
    fun observeAll(): Flow<UnsentWork>
}
