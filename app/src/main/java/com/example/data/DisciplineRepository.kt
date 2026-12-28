package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.domain.DisciplineEngine
import com.example.domain.DisciplineEvent
import com.example.domain.DisciplineEventType
import com.example.domain.GridStatus
import com.example.domain.IstDateUtil
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

sealed interface DepositActionResult {
    data class Struck(
        val cell: Int,
        val amount: Long,
        val completed: Boolean,
        val missResetApplied: Boolean,
        val missedDate: String? = null,
        val cellsLost: Int = 0,
        val amountLost: Long = 0L,
    ) : DepositActionResult

    data class Rejected(
        val reason: DisciplineEngine.RejectReason,
        val message: String,
        val missResetApplied: Boolean,
        val missedDate: String? = null,
        val cellsLost: Int = 0,
        val amountLost: Long = 0L,
    ) : DepositActionResult

    data class DuplicateIgnored(val requestId: String) : DepositActionResult
}

data class MissCheckNotification(
    val missedDate: String,
    val cellsLost: Int,
    val amountLost: Long,
    val n: Int,
    val subject: String,
    val body: String,
    val pushText: String,
)

class DisciplineRepository(
    private val db: FirebaseFirestore,
    private val cacheDao: CachedGridDao,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        cacheDao = AppCacheDatabase.getInstance(context.applicationContext).cachedGridDao(),
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun userDocRef(userId: String) = db.collection("users").document(userId)

    private fun gridsCollection(userId: String) = userDocRef(userId).collection("grids")

    private fun eventsCollection(userId: String) = userDocRef(userId).collection("events")

    fun observeCachedGrids(userId: String): Flow<List<SavingsGrid>> =
        cacheDao.observeGrids(userId).map { list -> list.map { it.toDomain() } }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            userDocRef(userId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    fun observeGrids(userId: String): Flow<List<SavingsGrid>> = flow {
        val path = "users/$userId/grids"
        emitAll(
            gridsCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val grids = snapshot.toObjects(
                        SavingsGrid::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                    try {
                        cacheDao.upsertAll(grids.map { CachedGridEntity.fromDomain(userId, it) })
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed updating Room cache", e)
                    }
                    grids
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
                },
        )
    }

    fun observeRecentEvents(userId: String): Flow<List<DisciplineEvent>> = flow {
        val path = "users/$userId/events"
        emitAll(
            eventsCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(40)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DisciplineEvent::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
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
                },
        )
    }

    /**
     * Ensures the user profile document exists in Firestore after Google Sign-In.
     */
    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val path = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            check(uid == user.uid) { "Signed-in user mismatch." }
            val ref = userDocRef(uid)
            val snapshot = ref.get().await()
            if (!snapshot.exists()) {
                val safeName = (user.displayName?.trim().takeIf { !it.isNullOrBlank() } ?: "Saver").take(120)
                val safeEmail = (user.email ?: "").take(254)
                val payload = mapOf<String, Any>(
                    "name" to safeName,
                    "email" to safeEmail,
                    "fcmTokens" to emptyList<String>(),
                    "missTemplate" to MissTemplate.default().toMap(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Obtains authoritative server time in IST by committing a serverTimestamp
     * sentinel and reading it directly from Source.SERVER, preventing device-clock tampering.
     */
    suspend fun fetchServerTodayIst(userId: String): Result<String> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val ref = userDocRef(uid)
            ref.update(
                mapOf(
                    "lastClockSyncAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            val serverSnap = ref.get(Source.SERVER).await()
            val serverTimestamp = serverSnap.getTimestamp("lastClockSyncAt")
                ?: return Result.failure(IllegalStateException("Unable to read server time."))
            val todayIst = IstDateUtil.formatDateIst(serverTimestamp.toDate().time)
            Result.success(todayIst)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    /**
     * Evaluates and applies any pending missed-day reset transactionally on the server clock.
     * Safe to invoke multiple times per day (strictly idempotent).
     */
    suspend fun checkMissedDay(userId: String, activeGridId: String): Result<MissCheckNotification?> {
        val gridPath = "users/$userId/grids/$activeGridId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val todayIst = fetchServerTodayIst(uid).getOrElse { return Result.failure(it) }

            val userRef = userDocRef(uid)
            val gridRef = gridsCollection(uid).document(activeGridId)
            val eventRef = eventsCollection(uid).document()

            val notification = db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                val gridSnap = tx.get(gridRef)
                val grid = gridSnap.toObject(
                    SavingsGrid::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ) ?: return@runTransaction null
                val user = userSnap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )

                val missResult = DisciplineEngine.evaluateMissedDay(grid, todayIst)
                if (!missResult.wasReset) return@runTransaction null

                val updates = mutableMapOf<String, Any?>(
                    "struck" to missResult.updatedGrid.struck,
                    "lastStrikeDate" to missResult.updatedGrid.lastStrikeDate,
                    "startDate" to missResult.updatedGrid.startDate,
                    "awaitingRestart" to missResult.updatedGrid.awaitingRestart,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                tx.update(gridRef, updates)

                if (missResult.shouldNotify && missResult.missedDate != null) {
                    val eventPayload = mapOf<String, Any>(
                        "type" to DisciplineEventType.MISS.name,
                        "amount" to missResult.amountLost,
                        "detail" to "Missed ${missResult.missedDate}: ${missResult.cellsLost} cells cleared.",
                        "gridId" to activeGridId,
                        "createdAt" to FieldValue.serverTimestamp(),
                    )
                    tx.set(eventRef, eventPayload)

                    val tpl = user?.missTemplate ?: MissTemplate.default()
                    val name = user?.name ?: "Saver"
                    MissCheckNotification(
                        missedDate = missResult.missedDate,
                        cellsLost = missResult.cellsLost,
                        amountLost = missResult.amountLost,
                        n = grid.nInt,
                        subject = MissTemplate.render(
                            tpl.subject, name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                        ),
                        body = MissTemplate.render(
                            tpl.body, name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                        ),
                        pushText = MissTemplate.render(
                            tpl.push, name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                        ),
                    )
                } else {
                    null
                }
            }.await()

            Result.success(notification)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, gridPath)
            Result.failure(e)
        }
    }

    /**
     * Creates a new active 10x10 savings grid. If reloading an existing active grid,
     * the old grid is atomically marked DISCARDED and a RELOAD event is recorded.
     */
    suspend fun createOrReloadGrid(
        userId: String,
        n: Long,
        existingActiveGridId: String?,
        isReload: Boolean,
    ): Result<String> {
        val path = "users/$userId/grids"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val nError = DisciplineEngine.validateN(n)
            require(nError == null) { nError ?: "Invalid amount" }

            val todayIst = fetchServerTodayIst(uid).getOrElse { return Result.failure(it) }
            val userRef = userDocRef(uid)
            val newGridId = UUID.randomUUID().toString()
            val newGridRef = gridsCollection(uid).document(newGridId)
            val eventRef = eventsCollection(uid).document()

            db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                val userLastStrikeDate = userSnap.getString("lastStrikeDate")
                val startDate = DisciplineEngine.computeStartDate(todayIst, userLastStrikeDate)

                if (existingActiveGridId != null) {
                    val oldRef = gridsCollection(uid).document(existingActiveGridId)
                    val oldSnap = tx.get(oldRef)
                    if (oldSnap.exists() && oldSnap.getString("status") == GridStatus.ACTIVE.name) {
                        tx.update(
                            oldRef,
                            mapOf(
                                "status" to GridStatus.DISCARDED.name,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                    }
                }

                val gridPayload = mapOf<String, Any>(
                    "n" to n,
                    "status" to GridStatus.ACTIVE.name,
                    "startDate" to startDate,
                    "struck" to emptyMap<String, String>(),
                    "awaitingRestart" to false,
                    "savedPngExported" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                tx.set(newGridRef, gridPayload)

                if (isReload) {
                    val eventPayload = mapOf<String, Any>(
                        "type" to DisciplineEventType.RELOAD.name,
                        "amount" to n,
                        "detail" to "Grid reloaded with base amount ₹$n (starts $startDate IST).",
                        "gridId" to newGridId,
                        "createdAt" to FieldValue.serverTimestamp(),
                    )
                    tx.set(eventRef, eventPayload)
                }
            }.await()

            Result.success(newGridId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Records a deposit using the exact Section 4.3 rule order inside an atomic Firestore
     * transaction, verified against the Firestore server clock and idempotent on [requestId].
     */
    suspend fun recordDeposit(
        userId: String,
        gridId: String,
        amount: Long,
        requestId: String,
    ): Result<DepositActionResult> {
        val gridPath = "users/$userId/grids/$gridId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(gridId.isNotBlank()) { "No active grid found." }
            require(amount > 0L) { "Deposit amount must be greater than zero." }
            require(requestId.isNotBlank()) { "Request ID is required." }

            val todayIst = fetchServerTodayIst(uid).getOrElse { return Result.failure(it) }
            val userRef = userDocRef(uid)
            val gridRef = gridsCollection(uid).document(gridId)
            val missEventRef = eventsCollection(uid).document()
            val primaryEventRef = eventsCollection(uid).document()
            val completeEventRef = eventsCollection(uid).document()

            val outcome = db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                val gridSnap = tx.get(gridRef)
                val grid = gridSnap.toObject(
                    SavingsGrid::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ) ?: error("Active grid no longer exists.")

                val userLastStrikeDate = userSnap.getString("lastStrikeDate")
                val lastProcessedRequestId = userSnap.getString("lastProcessedRequestId")

                val eval = DisciplineEngine.evaluateDeposit(
                    grid = grid,
                    userLastStrikeDate = userLastStrikeDate,
                    lastProcessedRequestId = lastProcessedRequestId,
                    amount = amount,
                    requestId = requestId,
                    todayIst = todayIst,
                )

                when (eval) {
                    is DisciplineEngine.DepositOutcome.DuplicateIgnored -> {
                        DepositActionResult.DuplicateIgnored(eval.requestId)
                    }

                    is DisciplineEngine.DepositOutcome.Rejected -> {
                        if (eval.missResetBeforeReject.wasReset) {
                            tx.update(
                                gridRef,
                                mapOf(
                                    "struck" to eval.gridAfterMissCheck.struck,
                                    "lastStrikeDate" to eval.gridAfterMissCheck.lastStrikeDate,
                                    "startDate" to eval.gridAfterMissCheck.startDate,
                                    "awaitingRestart" to eval.gridAfterMissCheck.awaitingRestart,
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            )
                            if (eval.missResetBeforeReject.shouldNotify && eval.missResetBeforeReject.missedDate != null) {
                                tx.set(
                                    missEventRef,
                                    mapOf<String, Any>(
                                        "type" to DisciplineEventType.MISS.name,
                                        "amount" to eval.missResetBeforeReject.amountLost,
                                        "detail" to "Missed ${eval.missResetBeforeReject.missedDate}: ${eval.missResetBeforeReject.cellsLost} cells cleared.",
                                        "gridId" to gridId,
                                        "createdAt" to FieldValue.serverTimestamp(),
                                    ),
                                )
                            }
                        }

                        tx.set(
                            primaryEventRef,
                            mapOf<String, Any>(
                                "type" to DisciplineEventType.REJECT.name,
                                "amount" to amount,
                                "detail" to eval.message.take(240),
                                "requestId" to requestId,
                                "gridId" to gridId,
                                "createdAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                        tx.update(
                            userRef,
                            mapOf(
                                "lastProcessedRequestId" to requestId,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )

                        DepositActionResult.Rejected(
                            reason = eval.reason,
                            message = eval.message,
                            missResetApplied = eval.missResetBeforeReject.wasReset && eval.missResetBeforeReject.shouldNotify,
                            missedDate = eval.missResetBeforeReject.missedDate,
                            cellsLost = eval.missResetBeforeReject.cellsLost,
                            amountLost = eval.missResetBeforeReject.amountLost,
                        )
                    }

                    is DisciplineEngine.DepositOutcome.Struck -> {
                        if (eval.missResetBeforeStrike.shouldNotify && eval.missResetBeforeStrike.missedDate != null) {
                            tx.set(
                                missEventRef,
                                mapOf<String, Any>(
                                    "type" to DisciplineEventType.MISS.name,
                                    "amount" to eval.missResetBeforeStrike.amountLost,
                                    "detail" to "Missed ${eval.missResetBeforeStrike.missedDate}: ${eval.missResetBeforeStrike.cellsLost} cells cleared.",
                                    "gridId" to gridId,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                ),
                            )
                        }

                        val gridUpdates = mutableMapOf<String, Any?>(
                            "struck" to eval.updatedGrid.struck,
                            "lastStrikeDate" to eval.updatedGrid.lastStrikeDate,
                            "startDate" to eval.updatedGrid.startDate,
                            "awaitingRestart" to false,
                            "status" to eval.updatedGrid.status,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                        if (eval.completed) {
                            gridUpdates["completedAt"] = FieldValue.serverTimestamp()
                        }
                        tx.update(gridRef, gridUpdates)

                        tx.update(
                            userRef,
                            mapOf(
                                "lastStrikeDate" to eval.updatedUserLastStrikeDate,
                                "lastProcessedRequestId" to requestId,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )

                        tx.set(
                            primaryEventRef,
                            mapOf<String, Any>(
                                "type" to DisciplineEventType.STRIKE.name,
                                "amount" to eval.amount,
                                "detail" to "Cell ${eval.cell} struck on $todayIst.",
                                "requestId" to requestId,
                                "gridId" to gridId,
                                "createdAt" to FieldValue.serverTimestamp(),
                            ),
                        )

                        if (eval.completed) {
                            tx.set(
                                completeEventRef,
                                mapOf<String, Any>(
                                    "type" to DisciplineEventType.COMPLETE.name,
                                    "amount" to eval.updatedGrid.totalAmount,
                                    "detail" to "All 100 cells struck! Grid completed.",
                                    "gridId" to gridId,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                ),
                            )
                        }

                        DepositActionResult.Struck(
                            cell = eval.cell,
                            amount = eval.amount,
                            completed = eval.completed,
                            missResetApplied = eval.missResetBeforeStrike.wasReset && eval.missResetBeforeStrike.shouldNotify,
                            missedDate = eval.missResetBeforeStrike.missedDate,
                            cellsLost = eval.missResetBeforeStrike.cellsLost,
                            amountLost = eval.missResetBeforeStrike.amountLost,
                        )
                    }
                }
            }.await()

            Result.success(outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, gridPath)
            Result.failure(e)
        }
    }

    suspend fun markGridPngExported(userId: String, gridId: String): Result<Unit> {
        val path = "users/$userId/grids/$gridId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            gridsCollection(uid).document(gridId).update(
                mapOf(
                    "savedPngExported" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMissTemplate(userId: String, template: MissTemplate): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val error = MissTemplate.validate(template)
            require(error == null) { error ?: "Invalid message template" }
            userDocRef(uid).update(
                mapOf(
                    "missTemplate" to template.toMap(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Deletes all user grids, events, user profile, local Room cache, and Firebase Auth user.
     */
    suspend fun deleteAccount(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }

            val gridDocs = gridsCollection(uid).get().await().documents
            val eventDocs = eventsCollection(uid).get().await().documents

            // Delete subcollections in batches of <= 400
            val allRefs = (gridDocs + eventDocs).map { it.reference }
            allRefs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }

            userDocRef(uid).delete().await()
            cacheDao.clearForUser(uid)

            val currentUser = auth.currentUser
            if (currentUser != null && currentUser.uid == uid) {
                currentUser.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "DisciplineRepo"
    }
}
