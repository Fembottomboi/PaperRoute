package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.ApproachDirection
import com.example.data.model.LanguageRule
import com.example.data.model.OptimizationMode
import com.example.data.model.RouteRecord
import com.example.data.model.RouteStop
import com.example.data.model.RuleSource
import com.example.data.model.StopConfidence
import com.example.data.model.TrainerMessage
import com.example.data.model.TurnBehavior
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

private const val FIRESTORE_WRITE_TIMEOUT_MS = 20_000L

open class RouteRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireActiveUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        return uid
    }

    fun observeRoutes(userId: String): Flow<List<RouteRecord>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/routes"
        emitAll(
            db.collection("users").document(userId).collection("routes")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RouteRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeStops(userId: String, routeId: String): Flow<List<RouteStop>> = flow {
        require(userId.isNotBlank() && routeId.isNotBlank())
        val path = "users/$userId/routes/$routeId/stops"
        emitAll(
            db.collection("users").document(userId)
                .collection("routes").document(routeId)
                .collection("stops")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RouteStop::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.originalOrder }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeLanguageRules(userId: String): Flow<List<LanguageRule>> = flow {
        require(userId.isNotBlank())
        val path = "users/$userId/languageRules"
        emitAll(
            db.collection("users").document(userId).collection("languageRules")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LanguageRule::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.token.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTrainerMessages(userId: String): Flow<List<TrainerMessage>> = flow {
        require(userId.isNotBlank())
        val path = "users/$userId/trainerMessages"
        emitAll(
            db.collection("users").document(userId).collection("trainerMessages")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TrainerMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    open suspend fun saveDecodedRouteWithStops(
        userId: String,
        route: RouteRecord,
        stops: List<RouteStop>
    ): Result<String> {
        var docPath = "users/$userId/routes"
        return try {
            val uid = requireActiveUserId(userId)
            val routesCol = db.collection("users").document(uid).collection("routes")
            val routeRef = routesCol.document()
            val routeId = routeRef.id
            docPath = routeRef.path

            val normalizedRoute = route.copy(
                stopCount = stops.size.toLong().coerceIn(0L, 3000L),
                completedCount = stops.count { it.completed }.toLong().coerceIn(0L, 3000L)
            )

            // Batch parent route + first chunk of stops atomically (<= 400 ops per WriteBatch)
            val firstChunk = stops.take(399)
            val firstBatch = db.batch()
            firstBatch.set(routeRef, normalizedRoute.toCreateMap(uid))
            firstChunk.forEach { stop ->
                val stopRef = routeRef.collection("stops").document()
                firstBatch.set(stopRef, stop.toCreateMap(uid, routeId))
            }
            withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                firstBatch.commit().await()
            }

            val remaining = stops.drop(399)
            remaining.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { stop ->
                    val stopRef = routeRef.collection("stops").document()
                    batch.set(stopRef, stop.toCreateMap(uid, routeId))
                }
                withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                    batch.commit().await()
                }
            }

            Result.success(routeId)
        } catch (e: TimeoutCancellationException) {
            val timeoutErr = Exception("Cloud save timed out. Please check your internet connection and try again.", e)
            handleFirestoreError(timeoutErr, OperationType.CREATE, docPath)
            Result.failure(timeoutErr)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun applyOptimizedOrder(
        userId: String,
        routeId: String,
        mode: OptimizationMode,
        stopsWithNewOrder: List<RouteStop>,
        originalDistanceMiles: Double,
        optimizedDistanceMiles: Double,
        originalMinutes: Long,
        optimizedMinutes: Long
    ): Result<Unit> {
        val routePath = "users/$userId/routes/$routeId"
        return try {
            val uid = requireActiveUserId(userId)
            require(routeId.isNotBlank())
            val routeRef = db.collection("users").document(uid).collection("routes").document(routeId)

            val firstChunk = stopsWithNewOrder.take(399)
            val firstBatch = db.batch()
            firstBatch.update(
                routeRef,
                mapOf(
                    "optimizationMode" to mode.name,
                    "originalDistanceMiles" to originalDistanceMiles.coerceIn(0.0, 5000.0),
                    "optimizedDistanceMiles" to optimizedDistanceMiles.coerceIn(0.0, 5000.0),
                    "originalMinutes" to originalMinutes.coerceIn(0L, 10000L),
                    "optimizedMinutes" to optimizedMinutes.coerceIn(0L, 10000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            firstChunk.forEach { stop ->
                if (stop.id.isNotBlank()) {
                    val stopRef = routeRef.collection("stops").document(stop.id)
                    firstBatch.update(
                        stopRef,
                        mapOf(
                            "optimizedOrder" to stop.optimizedOrder.coerceIn(0L, 3000L),
                            "latitude" to stop.latitude.coerceIn(-90.0, 90.0),
                            "longitude" to stop.longitude.coerceIn(-180.0, 180.0),
                            "geocoded" to stop.geocoded,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                firstBatch.commit().await()
            }

            stopsWithNewOrder.drop(399).chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { stop ->
                    if (stop.id.isNotBlank()) {
                        val stopRef = routeRef.collection("stops").document(stop.id)
                        batch.update(
                            stopRef,
                            mapOf(
                                "optimizedOrder" to stop.optimizedOrder.coerceIn(0L, 3000L),
                                "latitude" to stop.latitude.coerceIn(-90.0, 90.0),
                                "longitude" to stop.longitude.coerceIn(-180.0, 180.0),
                                "geocoded" to stop.geocoded,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
                withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                    batch.commit().await()
                }
            }

            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            val timeoutErr = Exception("Cloud optimization sync timed out. Please try again.", e)
            handleFirestoreError(timeoutErr, OperationType.UPDATE, routePath)
            Result.failure(timeoutErr)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, routePath)
            Result.failure(e)
        }
    }

    suspend fun setOptimizationMode(
        userId: String,
        routeId: String,
        mode: OptimizationMode
    ): Result<Unit> {
        val routePath = "users/$userId/routes/$routeId"
        return try {
            val uid = requireActiveUserId(userId)
            db.collection("users").document(uid).collection("routes").document(routeId)
                .update(
                    mapOf(
                        "optimizationMode" to mode.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, routePath)
            Result.failure(e)
        }
    }

    suspend fun toggleStopCompleted(
        userId: String,
        routeId: String,
        stopId: String,
        completed: Boolean,
        newCompletedCount: Long
    ): Result<Unit> {
        val stopPath = "users/$userId/routes/$routeId/stops/$stopId"
        return try {
            val uid = requireActiveUserId(userId)
            require(routeId.isNotBlank() && stopId.isNotBlank())
            val routeRef = db.collection("users").document(uid).collection("routes").document(routeId)
            val stopRef = routeRef.collection("stops").document(stopId)
            val batch = db.batch()
            batch.update(
                stopRef,
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                routeRef,
                mapOf(
                    "completedCount" to newCompletedCount.coerceIn(0L, 3000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, stopPath)
            Result.failure(e)
        }
    }

    suspend fun updateDecodedStops(
        userId: String,
        routeId: String,
        stops: List<RouteStop>
    ): Result<Unit> {
        val path = "users/$userId/routes/$routeId/stops"
        return try {
            val uid = requireActiveUserId(userId)
            val routeRef = db.collection("users").document(uid).collection("routes").document(routeId)
            stops.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { stop ->
                    if (stop.id.isNotBlank()) {
                        batch.update(
                            routeRef.collection("stops").document(stop.id),
                            mapOf(
                                "shorthandCode" to stop.shorthandCode.trim().take(40),
                                "turnInstruction" to stop.turnInstruction.trim().take(300).ifEmpty { "Follow route" },
                                "streetName" to stop.streetName.trim().take(200).ifEmpty { "Route Segment" },
                                "approachDirection" to ApproachDirection.fromRaw(stop.approachDirection).name,
                                "gateCode" to stop.gateCode.trim().take(80),
                                "deliveryNote" to stop.deliveryNote.trim().take(500),
                                "confidence" to StopConfidence.fromRaw(stop.confidence).name,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
                withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            val timeoutErr = Exception("Cloud update timed out. Please try again.", e)
            handleFirestoreError(timeoutErr, OperationType.UPDATE, path)
            Result.failure(timeoutErr)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteRouteWithStops(userId: String, routeId: String): Result<Unit> {
        val routePath = "users/$userId/routes/$routeId"
        return try {
            val uid = requireActiveUserId(userId)
            val routeRef = db.collection("users").document(uid).collection("routes").document(routeId)
            val stopDocs = routeRef.collection("stops").get().await().documents
            stopDocs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            routeRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, routePath)
            Result.failure(e)
        }
    }

    suspend fun saveLanguageRule(userId: String, rule: LanguageRule): Result<String> {
        var path = "users/$userId/languageRules"
        return try {
            val uid = requireActiveUserId(userId)
            require(rule.token.trim().isNotEmpty() && rule.meaning.trim().isNotEmpty()) {
                "Rule token and meaning cannot be blank"
            }
            val docRef = db.collection("users").document(uid).collection("languageRules").document()
            path = docRef.path
            docRef.set(rule.toCreateMap(uid)).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLanguageRule(
        userId: String,
        ruleId: String,
        token: String,
        meaning: String,
        turnBehavior: TurnBehavior,
        exampleLine: String
    ): Result<Unit> {
        val path = "users/$userId/languageRules/$ruleId"
        return try {
            val uid = requireActiveUserId(userId)
            require(ruleId.isNotBlank() && token.isNotBlank() && meaning.isNotBlank())
            db.collection("users").document(uid).collection("languageRules").document(ruleId)
                .update(
                    mapOf(
                        "token" to token.trim().take(40),
                        "meaning" to meaning.trim().take(240),
                        "turnBehavior" to turnBehavior.name,
                        "exampleLine" to exampleLine.trim().take(200),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLanguageRule(userId: String, ruleId: String): Result<Unit> {
        val path = "users/$userId/languageRules/$ruleId"
        return try {
            val uid = requireActiveUserId(userId)
            db.collection("users").document(uid).collection("languageRules").document(ruleId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addTrainerMessage(userId: String, message: TrainerMessage): Result<String> {
        var path = "users/$userId/trainerMessages"
        return try {
            val uid = requireActiveUserId(userId)
            val docRef = db.collection("users").document(uid).collection("trainerMessages").document()
            path = docRef.path
            withTimeout(FIRESTORE_WRITE_TIMEOUT_MS) {
                docRef.set(message.toCreateMap(uid)).await()
            }
            Result.success(docRef.id)
        } catch (e: TimeoutCancellationException) {
            val timeoutErr = Exception("Sending message timed out. Check connection.", e)
            handleFirestoreError(timeoutErr, OperationType.CREATE, path)
            Result.failure(timeoutErr)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markTrainerRuleApplied(userId: String, messageId: String): Result<Unit> {
        val path = "users/$userId/trainerMessages/$messageId"
        return try {
            val uid = requireActiveUserId(userId)
            db.collection("users").document(uid).collection("trainerMessages").document(messageId)
                .update(
                    mapOf(
                        "ruleApplied" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun seedStarterShorthandRules(userId: String): Result<Unit> {
        val path = "users/$userId/languageRules"
        return try {
            val uid = requireActiveUserId(userId)
            val starters = listOf(
                LanguageRule(
                    token = "XL",
                    meaning = "Turn left at cross street",
                    turnBehavior = TurnBehavior.LEFT.name,
                    exampleLine = "XL -- <HENDRY CREEK DR",
                    source = RuleSource.USER_MANUAL.name
                ),
                LanguageRule(
                    token = "XR",
                    meaning = "Turn right at cross street",
                    turnBehavior = TurnBehavior.RIGHT.name,
                    exampleLine = "XR -- ELECTRONICS LN>",
                    source = RuleSource.USER_MANUAL.name
                ),
                LanguageRule(
                    token = "VL",
                    meaning = "Veer left / fork left onto road",
                    turnBehavior = TurnBehavior.VEER_LEFT.name,
                    exampleLine = "VL -- SR-45",
                    source = RuleSource.USER_MANUAL.name
                ),
                LanguageRule(
                    token = "ON / M-ON",
                    meaning = "Continue or merge onto highway/arterial",
                    turnBehavior = TurnBehavior.MERGE.name,
                    exampleLine = "M-ON -- COLONIAL BLVD",
                    source = RuleSource.USER_MANUAL.name
                ),
                LanguageRule(
                    token = "<STREET / STREET>",
                    meaning = "Arrow shows cross-street side (< approaches left, > approaches right)",
                    turnBehavior = TurnBehavior.NOTE.name,
                    exampleLine = "X -- BRIARCLIFF RD>",
                    source = RuleSource.USER_MANUAL.name
                ),
                LanguageRule(
                    token = "# / *",
                    meaning = "Complex gate keypad code from header delivery note",
                    turnBehavior = TurnBehavior.GATE_CODE.name,
                    exampleLine = "Springs @ Cape Coral - #1590",
                    source = RuleSource.USER_MANUAL.name
                )
            )
            val batch = db.batch()
            val col = db.collection("users").document(uid).collection("languageRules")
            starters.forEach { rule ->
                batch.set(col.document(), rule.toCreateMap(uid))
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
