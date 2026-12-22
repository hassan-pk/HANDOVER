package com.handover.core.testing.data

import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeUnsentWorkRepository : UnsentWorkRepository {
    val work = MutableStateFlow(UnsentWork())

    override fun observe(): Flow<UnsentWork> = work

    override fun observeAll(): Flow<UnsentWork> = work
}
