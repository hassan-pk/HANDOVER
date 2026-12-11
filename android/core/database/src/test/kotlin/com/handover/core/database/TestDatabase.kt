package com.handover.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider

/** A fresh in-memory database, as the app builds it (same entities, DAOs and SQL). */
internal fun inMemoryDatabase(): HandoverDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HandoverDatabase::class.java)
        .allowMainThreadQueries()
        .build()
