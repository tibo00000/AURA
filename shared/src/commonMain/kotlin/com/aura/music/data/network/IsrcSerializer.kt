package com.aura.music.data.network

import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive

@OptIn(ExperimentalSerializationApi::class)
object IsrcSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor = String.serializer().nullable.descriptor

    override fun deserialize(decoder: Decoder): String? {
        if (decoder is JsonDecoder) {
            val value = decoder.decodeJsonElement() as? JsonPrimitive
            return normalizeIsrc(value?.takeIf { it.isString }?.content)
        }
        return if (decoder.decodeNotNullMark()) normalizeIsrc(decoder.decodeString()) else decoder.decodeNull()
    }

    override fun serialize(encoder: Encoder, value: String?) {
        val normalized = normalizeIsrc(value)
        if (normalized == null) encoder.encodeNull() else encoder.encodeString(normalized)
    }
}

@kotlinx.serialization.Serializable
data class RecordingMetadataDto(
    @kotlinx.serialization.Serializable(with = IsrcSerializer::class)
    val isrc: String? = null,
)
