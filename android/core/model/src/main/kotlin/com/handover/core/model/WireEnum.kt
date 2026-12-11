package com.handover.core.model

/**
 * An enum that mirrors a PostgreSQL enum type. [wireValue] is the exact database label,
 * so a rename in Kotlin can never silently change what is sent to or stored on the server.
 */
interface WireEnum {
    val wireValue: String
}

inline fun <reified E> wireEnumOf(value: String): E where E : Enum<E>, E : WireEnum =
    enumValues<E>().firstOrNull { it.wireValue == value }
        ?: throw IllegalArgumentException("Unknown ${E::class.simpleName} value: '$value'")
