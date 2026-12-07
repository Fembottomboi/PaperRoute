package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RouteSourceType {
    PHOTOS, PDF, MANUAL;

    companion object {
        fun fromRaw(raw: String?): RouteSourceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PHOTOS
    }
}

enum class OptimizationMode {
    ORIGINAL, OPTIMIZED_FASTEST;

    companion object {
        fun fromRaw(raw: String?): OptimizationMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ORIGINAL
    }
}

enum class ApproachDirection {
    LEFT, RIGHT, STRAIGHT, MERGE, VEER_LEFT, VEER_RIGHT, START;

    companion object {
        fun fromRaw(raw: String?): ApproachDirection =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STRAIGHT
    }
}

enum class StopConfidence {
    HIGH, MEDIUM, NEEDS_REVIEW;

    companion object {
        fun fromRaw(raw: String?): StopConfidence =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class TurnBehavior(val label: String) {
    LEFT("Turn Left"),
    RIGHT("Turn Right"),
    STRAIGHT("Continue Straight"),
    MERGE("Merge / Stay On"),
    VEER_LEFT("Veer Left"),
    VEER_RIGHT("Veer Right"),
    NOTE("Delivery Note"),
    GATE_CODE("Gate / Access Code");

    companion object {
        fun fromRaw(raw: String?): TurnBehavior =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NOTE
    }
}

enum class RuleSource {
    USER_MANUAL, AI_TRAINED;

    companion object {
        fun fromRaw(raw: String?): RuleSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USER_MANUAL
    }
}

enum class MessageRole {
    USER, MODEL;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USER
    }
}

@Keep
@IgnoreExtraProperties
data class RouteRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val regionHint: String = "",
    val rawHeaderNotes: String = "",
    val sourceType: String = RouteSourceType.PHOTOS.name,
    val pageCount: Long = 1L,
    val optimizationMode: String = OptimizationMode.ORIGINAL.name,
    val originalDistanceMiles: Double = 0.0,
    val optimizedDistanceMiles: Double = 0.0,
    val originalMinutes: Long = 0L,
    val optimizedMinutes: Long = 0L,
    val stopCount: Long = 0L,
    val completedCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val sourceTypeEnum: RouteSourceType get() = RouteSourceType.fromRaw(sourceType)
    val optimizationModeEnum: OptimizationMode get() = OptimizationMode.fromRaw(optimizationMode)

    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "title" to title.trim().take(120).ifEmpty { "Newspaper Route" },
        "regionHint" to regionHint.trim().take(120),
        "rawHeaderNotes" to rawHeaderNotes.trim().take(2000),
        "sourceType" to RouteSourceType.fromRaw(sourceType).name,
        "pageCount" to pageCount.coerceIn(0L, 200L),
        "optimizationMode" to OptimizationMode.fromRaw(optimizationMode).name,
        "originalDistanceMiles" to originalDistanceMiles.coerceIn(0.0, 5000.0),
        "optimizedDistanceMiles" to optimizedDistanceMiles.coerceIn(0.0, 5000.0),
        "originalMinutes" to originalMinutes.coerceIn(0L, 10000L),
        "optimizedMinutes" to optimizedMinutes.coerceIn(0L, 10000L),
        "stopCount" to stopCount.coerceIn(0L, 3000L),
        "completedCount" to completedCount.coerceIn(0L, 3000L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class RouteStop(
    @DocumentId val id: String = "",
    val routeId: String = "",
    val userId: String = "",
    val originalOrder: Long = 0L,
    val optimizedOrder: Long = 0L,
    val rawLine: String = "",
    val shorthandCode: String = "",
    val turnInstruction: String = "",
    val streetName: String = "",
    val approachDirection: String = ApproachDirection.STRAIGHT.name,
    val gateCode: String = "",
    val deliveryNote: String = "",
    val prdCount: Long = 0L,
    val srvCount: Long = 0L,
    val drwCount: Long = 0L,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val geocoded: Boolean = false,
    val completed: Boolean = false,
    val confidence: String = StopConfidence.MEDIUM.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val approachDirectionEnum: ApproachDirection get() = ApproachDirection.fromRaw(approachDirection)
    val confidenceEnum: StopConfidence get() = StopConfidence.fromRaw(confidence)

    fun toCreateMap(uid: String, parentRouteId: String): Map<String, Any> = mapOf(
        "routeId" to parentRouteId,
        "userId" to uid,
        "originalOrder" to originalOrder.coerceIn(0L, 3000L),
        "optimizedOrder" to optimizedOrder.coerceIn(0L, 3000L),
        "rawLine" to rawLine.trim().take(300).ifEmpty { streetName.trim().take(300).ifEmpty { "Stop" } },
        "shorthandCode" to shorthandCode.trim().take(40),
        "turnInstruction" to turnInstruction.trim().take(300).ifEmpty { "Continue along route" },
        "streetName" to streetName.trim().take(200).ifEmpty { "Route Segment" },
        "approachDirection" to ApproachDirection.fromRaw(approachDirection).name,
        "gateCode" to gateCode.trim().take(80),
        "deliveryNote" to deliveryNote.trim().take(500),
        "prdCount" to prdCount.coerceIn(0L, 10000L),
        "srvCount" to srvCount.coerceIn(0L, 10000L),
        "drwCount" to drwCount.coerceIn(0L, 10000L),
        "latitude" to latitude.coerceIn(-90.0, 90.0),
        "longitude" to longitude.coerceIn(-180.0, 180.0),
        "geocoded" to geocoded,
        "completed" to completed,
        "confidence" to StopConfidence.fromRaw(confidence).name,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class LanguageRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val token: String = "",
    val meaning: String = "",
    val turnBehavior: String = TurnBehavior.NOTE.name,
    val exampleLine: String = "",
    val source: String = RuleSource.USER_MANUAL.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val turnBehaviorEnum: TurnBehavior get() = TurnBehavior.fromRaw(turnBehavior)
    val sourceEnum: RuleSource get() = RuleSource.fromRaw(source)

    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "token" to token.trim().take(40).ifEmpty { "?" },
        "meaning" to meaning.trim().take(240).ifEmpty { "Custom instruction" },
        "turnBehavior" to TurnBehavior.fromRaw(turnBehavior).name,
        "exampleLine" to exampleLine.trim().take(200),
        "source" to RuleSource.fromRaw(source).name,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class TrainerMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val text: String = "",
    val proposedRuleToken: String? = null,
    val proposedRuleMeaning: String? = null,
    val proposedRuleBehavior: String? = null,
    val proposedRuleExample: String? = null,
    val ruleApplied: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: MessageRole get() = MessageRole.fromRaw(role)

    fun toCreateMap(uid: String): Map<String, Any> {
        val rawMap = mutableMapOf<String, Any?>(
            "userId" to uid,
            "role" to MessageRole.fromRaw(role).name,
            "text" to text.trim().take(4000).ifEmpty { "..." },
            "proposedRuleToken" to proposedRuleToken?.trim()?.take(40)?.ifBlank { null },
            "proposedRuleMeaning" to proposedRuleMeaning?.trim()?.take(240)?.ifBlank { null },
            "proposedRuleBehavior" to proposedRuleBehavior?.let { TurnBehavior.fromRaw(it).name },
            "proposedRuleExample" to proposedRuleExample?.trim()?.take(200)?.ifBlank { null },
            "ruleApplied" to ruleApplied,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return rawMap.filterValues { it != null } as Map<String, Any>
    }
}
