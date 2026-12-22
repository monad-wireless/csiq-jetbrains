package dev.dubec.monad.csiq.format

/**
 * The 802.11bf-shaped sensing label of one record, TLV `0x30` (csid 0.5.0+).
 *
 * It says which measurement a frame belongs to and nothing about how the frame
 * was sounded: the soundings are ordinary data frames, not NDPs.
 */
data class SensingLabel(
    /** The kind byte, verbatim. [kindName] is null for one the spec does not name. */
    val kind: Int,
    /** Measurement setup ID, chosen by the initiator. */
    val setupId: Int,
    /** Record delivery minus datagram receive, host time, microseconds. Signed. */
    val offsetUs: Int,
    /** Measurement instance ID, an unsigned 64-bit value. 0 for setup and termination. */
    val instanceId: Long,
    /**
     * The SENDER's wall clock at send, unsigned nanoseconds since the epoch.
     *
     * 0 means unknown. This is another node's clock, so it is not comparable
     * with this record's `UNIX_TS_NS` without that node's offset.
     */
    val peerTxUnixNs: Long,
) {
    val kindName: String?
        get() = when (kind) {
            1 -> "setup request"
            2 -> "setup response"
            3 -> "SI2SR"
            4 -> "SR2SI"
            5 -> "termination"
            else -> null
        }

    /** One line for the record inspector. */
    fun describe(): String = buildString {
        append(kindName ?: "unnamed kind $kind")
        append(", setup ").append(setupId)
        append(", instance ").append(java.lang.Long.toUnsignedString(instanceId))
        append(", delivered %+d us from the datagram".fmt(offsetUs))
        if (peerTxUnixNs == 0L) {
            append(", sender clock unknown")
        } else {
            append(", sent at ").append(java.lang.Long.toUnsignedString(peerTxUnixNs))
            append(" ns on the SENDER's clock")
        }
    }

    companion object {
        /** The only label version defined. */
        const val VERSION: Int = 1

        /** Bytes of a version 1 value. A later writer may append more. */
        const val LENGTH: Int = 24

        /**
         * Decode the value at [pos], or null when it carries no usable label.
         *
         * An unknown version or a short value is never an error: the spec has a
         * reader skip it like an unknown type code and keep the record.
         */
        fun decode(b: ByteArray, pos: Int, len: Int): SensingLabel? {
            if (len < LENGTH || (b[pos].toInt() and 0xFF) != VERSION) return null
            return SensingLabel(
                kind = b[pos + 1].toInt() and 0xFF,
                setupId = le16(b, pos + 2),
                offsetUs = le32(b, pos + 4),
                instanceId = le64(b, pos + 8),
                peerTxUnixNs = le64(b, pos + 16),
            )
        }
    }
}

/** The `sensing_labels` group of a session block: what the container's labels mean. */
class SensingLabelsGroup(private val json: JsonValue.Obj) {
    val role: String? get() = json.path("role").asString()
    val setupId: Long? get() = json.path("setup_id").asLong()

    /** Why the container carries no labels, when it carries none. */
    val error: String? get() = json.path("error").asString()

    /**
     * The transmitters whose records can carry a label.
     *
     * One peer is written as `peer_mac`. A responder with several stations
     * (csid 0.6.0+) writes `peers` and leaves `peer_mac` out.
     */
    val peers: List<String>
        get() = (json.path("peers") as? JsonValue.Arr)?.items?.mapNotNull { it.asString() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(json.path("peer_mac").asString())

    val peerRecords: Long? get() = json.path("join", "peer_records").asLong()
    val labelled: Long? get() = json.path("join", "labelled").asLong()
    val eventsWithoutRecord: Long? get() = json.path("join", "events_without_record").asLong()

    companion object {
        /** The group inside a session block or a `metadata.json`, or null. */
        fun of(session: JsonValue?): SensingLabelsGroup? =
            (session.path("sensing_labels") as? JsonValue.Obj)?.let(::SensingLabelsGroup)
    }
}

/**
 * What it means that a record carries no `SENSING` field.
 *
 * The absence is not evidence by itself. Only the session block turns it into
 * "not a sensing frame", and reading it so without that block is the mistake
 * the specification's table exists to prevent.
 */
enum class SensingAbsence(val meaning: String) {
    NOT_SENSING("a record without a label is not a sensing frame"),
    JOIN_FAILED("a record without a label is UNKNOWN: the join did not run for this container"),
    LABELS_LOST(
        "a record without a label is UNKNOWN: the session block claims labels and no record carries " +
            "one; a re-export by an older csid can cause this",
    ),
    NOT_LABELLED("the writer did not label, so the absence says nothing"),
    RAW_STREAM("the raw driver stream never carries labels; open the container beside it"),
    ;

    companion object {
        /** The specification's table, plus its consistency rule, for a container. */
        fun of(group: SensingLabelsGroup?, labelledRecords: Int): SensingAbsence = when {
            group == null -> NOT_LABELLED
            group.error != null -> JOIN_FAILED
            labelledRecords == 0 && (group.labelled ?: 0L) > 0L -> LABELS_LOST
            else -> NOT_SENSING
        }
    }
}
