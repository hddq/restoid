package io.github.hddq.restoid.util

import kotlinx.serialization.json.Json

/** Shared compact Json that tolerates unknown keys. */
val LenientJson = Json { ignoreUnknownKeys = true }

/** Shared pretty-printed Json that tolerates unknown keys. */
val PrettyLenientJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

/** Shared pretty-printed Json that tolerates unknown keys and encodes default values. */
val PrettyEncodeDefaultsJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
}
