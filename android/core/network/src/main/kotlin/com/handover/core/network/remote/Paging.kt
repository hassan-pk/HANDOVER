package com.handover.core.network.remote

import io.github.jan.supabase.postgrest.result.PostgrestResult
import kotlinx.serialization.json.Json

/** Ids per request: a UUID list goes into the URL, whose length servers limit. */
internal const val ID_CHUNK = 100

/** The API returns at most this many rows per request, whatever was asked for. */
internal const val MAX_ROWS = 1000L

/** Every row of a query with a stable order, whose request for one range of rows is [fetch]. */
internal inline fun <T> allPages(fetch: (LongRange) -> List<T>): List<T> {
    val rows = mutableListOf<T>()
    while (true) {
        val from = rows.size.toLong()
        val page = fetch(from until from + MAX_ROWS)
        rows += page
        if (page.size < MAX_ROWS) return rows
    }
}

internal inline fun <reified T> PostgrestResult.decodePage(json: Json): List<T> = json.decodeFromString(data)
