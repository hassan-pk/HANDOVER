package com.handover.core.database

import androidx.room.withTransaction

/**
 * Runs several DAO writes as one database transaction, e.g. a handover's local rows together with
 * its outbox entries, so that a process death can never leave one without the other.
 */
interface TransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

internal class RoomTransactionRunner(private val db: HandoverDatabase) : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = db.withTransaction { block() }
}
