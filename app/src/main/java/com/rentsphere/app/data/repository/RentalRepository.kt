package com.rentsphere.app.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.rentsphere.app.data.model.*
import com.rentsphere.app.util.DeviceNotificationHelper
import com.rentsphere.app.util.RentSphereErrorHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

class RentalRepository(
    private val context: Context? = null,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val storage: FirebaseStorage = runCatching {
        FirebaseStorage.getInstance("gs://rentsphere-9a9a2.firebasestorage.app")
    }.getOrElse { FirebaseStorage.getInstance() }
) {
    private val itemsCollection = db.collection("items")
    private val bookingsCollection = db.collection("bookings")
    private val usersCollection = db.collection("users")
    private val reviewsCollection = db.collection("reviews")
    private val notificationsCollection = db.collection("notifications")
    private val ticketsCollection = db.collection("support_tickets")
    private val adminLogsCollection = db.collection("admin_audit_logs")
    private val adminUsersCollection = db.collection("adminUsers")
    private val secureAuditLogsCollection = db.collection("adminAuditLogs")
    private val functions = com.google.firebase.functions.FirebaseFunctions.getInstance("us-central1")

    private fun parseRentalItemDoc(doc: com.google.firebase.firestore.DocumentSnapshot): RentalItem? {
        return runCatching {
            val parsed = doc.toObject(RentalItem::class.java)?.copy(id = doc.id) ?: return@runCatching null
            val approved = doc.getBoolean("approvedByAdmin")
                ?: doc.getBoolean("isApprovedByAdmin")
                ?: parsed.isApprovedByAdmin
            val available = doc.getBoolean("isAvailable")
                ?: doc.getBoolean("available")
                ?: parsed.isAvailable
            val invStatus = doc.getString("inventoryStatus")?.ifBlank { "ACTIVE" }
                ?: parsed.inventoryStatus.ifBlank { "ACTIVE" }
            parsed.copy(
                isApprovedByAdmin = approved,
                isAvailable = available,
                inventoryStatus = invStatus
            )
        }.getOrNull()
    }

    data class PaginatedItemsPage(
        val items: List<RentalItem>,
        val lastDocument: com.google.firebase.firestore.DocumentSnapshot?,
        val hasMore: Boolean,
        val usedFallbackCursor: Boolean = false
    )

    private fun isEligiblePublicListing(item: RentalItem): Boolean {
        return item.isAvailable &&
            item.isApprovedByAdmin &&
            !item.moderationStatus.equals("SUSPENDED", ignoreCase = true) &&
            !item.moderationStatus.equals("ARCHIVED", ignoreCase = true) &&
            !item.moderationStatus.equals("REJECTED", ignoreCase = true) &&
            !item.moderationStatus.equals("PENDING_REVIEW", ignoreCase = true) &&
            item.inventoryStatus.equals("ACTIVE", ignoreCase = true)
    }

    @Volatile
    private var cachedFirstPage: PaginatedItemsPage? = null
    @Volatile
    private var cachedFirstPageAtMs: Long = 0L
    private val uploadedThumbnailByOriginalUrl = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun invalidateCatalogCache() {
        cachedFirstPage = null
        cachedFirstPageAtMs = 0L
    }

    /**
     * Cursor-paginated Firestore fetch for approved marketplace listings.
     * Uses the deployed composite index (approvedByAdmin ASC, isAvailable ASC, createdAt DESC)
     * and gracefully falls back to document-ID cursor pagination for legacy items lacking createdAt.
     * Caches page 1 for 60s in memory to prevent redundant Firestore reads on tab/config transitions.
     */
    suspend fun fetchApprovedItemsPage(
        pageSize: Int = 16,
        lastDocument: com.google.firebase.firestore.DocumentSnapshot? = null,
        useFallbackCursor: Boolean = false,
        forceRefresh: Boolean = false
    ): Result<PaginatedItemsPage> = runCatching {
        val now = System.currentTimeMillis()
        if (lastDocument == null && !forceRefresh) {
            val cached = cachedFirstPage
            if (cached != null && (now - cachedFirstPageAtMs) < 60_000L) {
                return@runCatching cached
            }
        }

        val safePageSize = pageSize.coerceIn(4, 40).toLong()

        suspend fun runIndexedQuery(): com.google.firebase.firestore.QuerySnapshot {
            var q = itemsCollection
                .whereEqualTo("approvedByAdmin", true)
                .whereEqualTo("isAvailable", true)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(safePageSize)
            if (lastDocument != null) {
                q = q.startAfter(lastDocument)
            }
            return q.get().await()
        }

        suspend fun runFallbackQuery(): com.google.firebase.firestore.QuerySnapshot {
            var q = itemsCollection
                .whereEqualTo("approvedByAdmin", true)
                .orderBy(com.google.firebase.firestore.FieldPath.documentId())
                .limit(safePageSize)
            if (lastDocument != null) {
                q = q.startAfter(lastDocument)
            }
            return q.get().await()
        }

        val (snapshot, usedFallback) = if (useFallbackCursor) {
            runFallbackQuery() to true
        } else {
            val primary = runCatching { runIndexedQuery() }.getOrNull()
            if (primary != null && (primary.documents.isNotEmpty() || lastDocument != null)) {
                primary to false
            } else {
                // Fallback handles legacy items missing explicit createdAt/isAvailable fields
                runFallbackQuery() to true
            }
        }

        val docs = snapshot.documents
        val parsed = docs.mapNotNull { parseRentalItemDoc(it) }
            .filter { isEligiblePublicListing(it) }

        val page = PaginatedItemsPage(
            items = parsed,
            lastDocument = docs.lastOrNull(),
            hasMore = docs.size >= safePageSize.toInt(),
            usedFallbackCursor = usedFallback
        )
        if (lastDocument == null) {
            cachedFirstPage = page
            cachedFirstPageAtMs = System.currentTimeMillis()
        }
        page
    }

    /** Real-time stream of approved & available rental items (bounded for efficiency) */
    fun observeItems(limitCount: Long = 60L): Flow<List<RentalItem>> = callbackFlow {
        val registration = itemsCollection
            .whereEqualTo("approvedByAdmin", true)
            .limit(limitCount)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.e("RentalRepository", "observeItems listener failed: ${error.message}", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { parseRentalItemDoc(it) }
                    ?.filter { isEligiblePublicListing(it) }
                    .orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of all items for Admin governance (approved + pending approval) */
    fun observeAllItemsForAdmin(): Flow<List<RentalItem>> = callbackFlow {
        val registration = itemsCollection.addSnapshotListener { snapshot, error ->
            if (error != null) {
                android.util.Log.e("RentalRepository", "observeAllItemsForAdmin listener failed: ${error.message}", error)
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { parseRentalItemDoc(it) }.orEmpty()
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of items published by a specific Renter */
    fun observeItemsForOwner(ownerId: String): Flow<List<RentalItem>> = callbackFlow {
        val registration = itemsCollection
            .whereEqualTo("ownerId", ownerId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.e("RentalRepository", "observeItemsForOwner listener failed: ${error.message}", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { parseRentalItemDoc(it) }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    private fun readLongField(raw: Any?, default: Long = 0L): Long {
        return when (raw) {
            is Number -> raw.toLong()
            is com.google.firebase.Timestamp -> raw.toDate().time
            is String -> raw.trim().toLongOrNull() ?: default
            else -> default
        }
    }

    private fun readIntField(raw: Any?, default: Int = 0): Int {
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: default
            else -> default
        }
    }

    private fun parsePricingSnapshot(raw: Any?): BookingPricingSnapshot? {
        val map = raw as? Map<*, *> ?: return null
        return BookingPricingSnapshot(
            durationMode = (map["durationMode"] as? String)?.ifBlank { "twenty_four_hour_periods" } ?: "twenty_four_hour_periods",
            agreedDurationMs = readLongField(map["agreedDurationMs"]),
            numberOfPeriods = readIntField(map["numberOfPeriods"], 1).coerceAtLeast(1),
            rentalChargePaise = readLongField(map["rentalChargePaise"]),
            securityDepositPaise = readLongField(map["securityDepositPaise"]),
            deliveryFeePaise = readLongField(map["deliveryFeePaise"]),
            taxesPaise = readLongField(map["taxesPaise"]),
            discountsPaise = readLongField(map["discountsPaise"]),
            grandTotalPaise = readLongField(map["grandTotalPaise"]),
            platformCommissionPaise = readLongField(map["platformCommissionPaise"]),
            currency = (map["currency"] as? String)?.ifBlank { "INR" } ?: "INR",
            calculatedAt = readLongField(map["calculatedAt"]),
            rentalDurationMode = (map["rentalDurationMode"] as? String).orEmpty(),
            taxPaise = readLongField(map["taxPaise"]),
            discountPaise = readLongField(map["discountPaise"]),
            totalAmountPaise = readLongField(map["totalAmountPaise"])
        )
    }

    /**
     * Resilient Firestore booking parser supporting both Schema v2 backend docs (which may store
     * null unset timestamps, `requestedStartAt`/`requestedEndAt`, `rentalDurationMs`, and paise
     * `pricingSnapshot`) and legacy docs without silently dropping records on `toObject()` failures.
     */
    internal fun parseBookingDocument(doc: com.google.firebase.firestore.DocumentSnapshot): BookingRequest? {
        val data = doc.data ?: return null
        val pricingSnapshot = parsePricingSnapshot(data["pricingSnapshot"])
        val statusRaw = (data["status"] as? String)?.trim()?.uppercase().orEmpty()
        val parsedStatus = runCatching { BookingStatus.valueOf(statusRaw) }.getOrElse {
            when (statusRaw) {
                "PAYMENT_PENDING" -> BookingStatus.PENDING_PAYMENT
                "APPROVED", "CONFIRMED" -> BookingStatus.APPROVED_AWAITING_PICKUP
                "IN_USE" -> BookingStatus.ACTIVE_IN_USE
                else -> BookingStatus.PENDING_APPROVAL
            }
        }
        val scopeRaw = (data["selectedScope"] as? String)?.trim()?.uppercase().orEmpty()
        val parsedScope = runCatching { GeoScope.valueOf(scopeRaw) }.getOrDefault(GeoScope.CITY_WIDE)
        val partnerRaw = (data["deliveryPartner"] as? String)?.trim()?.uppercase().orEmpty()
        val parsedPartner = if (partnerRaw.isNotBlank()) runCatching { DeliveryPartner.valueOf(partnerRaw) }.getOrNull() else null
        val returnPartnerRaw = (data["returnDeliveryPartner"] as? String)?.trim()?.uppercase().orEmpty()
        val parsedReturnPartner = if (returnPartnerRaw.isNotBlank()) runCatching { DeliveryPartner.valueOf(returnPartnerRaw) }.getOrNull() else null

        val createdAt = readLongField(data["createdAt"], System.currentTimeMillis())
        val reqStart = readLongField(data["requestedStartTimestamp"], readLongField(data["requestedStartAt"], 0L))
        val reqEnd = readLongField(data["requestedEndTimestamp"], readLongField(data["requestedEndAt"], 0L))
        val agreedMs = readLongField(
            data["agreedDurationMs"],
            readLongField(data["rentalDurationMs"], pricingSnapshot?.agreedDurationMs ?: 0L)
        )
        val periods = readIntField(
            data["numberOfPeriods"],
            pricingSnapshot?.numberOfPeriods ?: readIntField(data["durationDays"], 1)
        ).coerceAtLeast(1)
        val durationDays = readIntField(
            data["durationDays"],
            if (agreedMs > 0L) kotlin.math.ceil(agreedMs.toDouble() / 86_400_000.0).toInt().coerceAtLeast(1) else periods
        ).coerceAtLeast(1)

        val rentalSubtotalInr = readIntField(
            data["rentalSubtotalInr"],
            ((pricingSnapshot?.rentalChargePaise ?: 0L) / 100L).toInt()
        )
        val refundableDepositInr = readIntField(
            data["refundableDepositInr"],
            ((pricingSnapshot?.securityDepositPaise ?: 0L) / 100L).toInt()
        )
        val logisticsFeeInr = readIntField(
            data["logisticsFeeInr"],
            ((pricingSnapshot?.deliveryFeePaise ?: 0L) / 100L).toInt()
        )

        return BookingRequest(
            id = (data["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
            itemId = (data["itemId"] as? String).orEmpty(),
            itemTitle = (data["itemTitle"] as? String).orEmpty(),
            takerId = (data["takerId"] as? String).orEmpty(),
            takerName = (data["takerName"] as? String).orEmpty(),
            takerEmail = (data["takerEmail"] as? String).orEmpty(),
            ownerId = (data["ownerId"] as? String).orEmpty(),
            ownerEmail = (data["ownerEmail"] as? String).orEmpty(),
            selectedScope = parsedScope,
            durationDays = durationDays,
            rentalSubtotalInr = rentalSubtotalInr,
            damageShieldInr = readIntField(data["damageShieldInr"]),
            logisticsFeeInr = logisticsFeeInr,
            refundableDepositInr = refundableDepositInr,
            status = parsedStatus,
            handoverRecordId = data["handoverRecordId"] as? String,
            deliveryPartner = parsedPartner,
            trackingNumber = data["trackingNumber"] as? String,
            returnDeliveryPartner = parsedReturnPartner,
            returnTrackingNumber = data["returnTrackingNumber"] as? String,
            startDateDelayDays = readIntField(data["startDateDelayDays"]),
            extendedDays = readIntField(data["extendedDays"]),
            rentalStartTimestamp = readLongField(data["rentalStartTimestamp"], reqStart),
            rentalEndTimestamp = readLongField(data["rentalEndTimestamp"], reqEnd),
            isEarlyReturnRequested = data["isEarlyReturnRequested"] as? Boolean ?: false,
            earlyReturnNotes = (data["earlyReturnNotes"] as? String).orEmpty(),
            returnProofImageUrl = data["returnProofImageUrl"] as? String,
            isRecentPhotoRequested = data["isRecentPhotoRequested"] as? Boolean ?: false,
            recentConditionImageUrl = data["recentConditionImageUrl"] as? String,
            declineReason = (data["declineReason"] as? String).orEmpty(),
            createdAt = createdAt,
            durationMode = (data["durationMode"] as? String)?.ifBlank { "TWENTY_FOUR_HOUR_PERIODS" } ?: "TWENTY_FOUR_HOUR_PERIODS",
            numberOfPeriods = periods,
            requestedStartTimestamp = reqStart,
            requestedEndTimestamp = reqEnd,
            agreedDurationMs = agreedMs,
            actualHandoverAt = readLongField(data["actualHandoverAt"]),
            rentalDueAt = readLongField(data["rentalDueAt"]),
            rentalStartedAt = readLongField(data["rentalStartedAt"]),
            actualRentalDurationMs = readLongField(data["actualRentalDurationMs"]),
            returnReceivedAt = readLongField(data["returnReceivedAt"]),
            overdueDurationMs = readLongField(data["overdueDurationMs"]),
            lateFeePaise = readLongField(data["lateFeePaise"]),
            responsibleDelayParty = (data["responsibleDelayParty"] as? String)?.ifBlank { "NONE" } ?: "NONE",
            pricingSnapshot = pricingSnapshot,
            returnMethod = (data["returnMethod"] as? String)?.ifBlank { "VENDOR_PICKUP" } ?: "VENDOR_PICKUP",
            returnStatus = (data["returnStatus"] as? String)?.ifBlank { "NOT_REQUESTED" } ?: "NOT_REQUESTED",
            paymentMethod = (data["paymentMethod"] as? String)?.ifBlank { "CASH_ON_DELIVERY" } ?: "CASH_ON_DELIVERY",
            quantity = readIntField(data["quantity"], 1).coerceAtLeast(1),
            checkoutId = data["checkoutId"] as? String,
            paymentStatus = (data["paymentStatus"] as? String)?.ifBlank { "PENDING" } ?: "PENDING",
            paymentId = data["paymentId"] as? String,
            deliveryMethod = (data["deliveryMethod"] as? String)?.ifBlank { "VENDOR_DELIVERY" } ?: "VENDOR_DELIVERY",
            deliveryAddress = (data["deliveryAddress"] as? String).orEmpty(),
            destinationPinCode = data["destinationPinCode"] as? String,
            activeReturnRequestId = data["activeReturnRequestId"] as? String,
            cancellationReason = (data["cancellationReason"] as? String).orEmpty(),
            deliveryTrackingStatus = (data["deliveryTrackingStatus"] as? String).orEmpty(),
            trackingSource = (data["trackingSource"] as? String).orEmpty(),
            deliveryProofImageUrl = data["deliveryProofImageUrl"] as? String,
            deliveryFailureReason = (data["deliveryFailureReason"] as? String).orEmpty(),
            deliveryNotes = (data["deliveryNotes"] as? String).orEmpty(),
            deliveryUpdatedAt = readLongField(data["deliveryUpdatedAt"]),
            reservationId = (data["reservationId"] as? String).orEmpty(),
            reservationExpiresAt = readLongField(data["reservationExpiresAt"]),
            handoverChallengeToken = data["handoverChallengeToken"] as? String
        )
    }

    private fun buildBookingsQueryForUser(user: UserProfile): Query {
        return when (user.effectiveRole) {
            UserRole.ADMIN, UserRole.SUPER_ADMIN -> bookingsCollection
            UserRole.RENTER -> bookingsCollection.whereEqualTo("ownerId", user.uid)
            UserRole.TAKER -> bookingsCollection.whereEqualTo("takerId", user.uid)
        }
    }

    /**
     * Error-aware real-time stream of bookings scoped strictly to Borrower (takerId),
     * Owner (ownerId), or authorized Admin. Never silently turns Firestore errors into empty lists.
     */
    fun observeBookingsStateForUser(user: UserProfile): Flow<BookingsStreamState> = callbackFlow {
        if (user.uid.isBlank()) {
            trySend(BookingsStreamState(bookings = emptyList(), isLoading = false))
            awaitClose {}
            return@callbackFlow
        }
        trySend(BookingsStreamState(bookings = emptyList(), isLoading = true))
        val query = buildBookingsQueryForUser(user)
        val registration = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                val isPermDenied = error.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                Log.e("RentalRepository", "observeBookingsForUser failed (${user.effectiveRole}, uid=${user.uid}): ${error.message}", error)
                val friendly = if (isPermDenied) {
                    "Permission denied while loading bookings. Please sign out and sign in again, or contact support if this persists."
                } else {
                    "Unable to load bookings right now (${error.localizedMessage ?: "network error"}). Tap Retry to refresh."
                }
                trySend(
                    BookingsStreamState(
                        bookings = emptyList(),
                        isLoading = false,
                        errorMessage = friendly,
                        isPermissionDenied = isPermDenied
                    )
                )
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { doc ->
                runCatching { parseBookingDocument(doc) }
                    .onFailure { ex -> Log.e("RentalRepository", "Failed to parse booking ${doc.id}: ${ex.message}", ex) }
                    .getOrNull()
            }?.sortedByDescending { it.createdAt }.orEmpty()
            trySend(
                BookingsStreamState(
                    bookings = list,
                    isLoading = false,
                    errorMessage = null,
                    isPermissionDenied = false
                )
            )
        }
        awaitClose { registration.remove() }
    }

    /** One-shot authoritative Firestore refresh for pull-to-refresh and post-booking verification */
    suspend fun fetchBookingsForUserOnce(user: UserProfile): Result<List<BookingRequest>> = runCatching {
        if (user.uid.isBlank()) return@runCatching emptyList()
        val snap = buildBookingsQueryForUser(user).get().await()
        snap.documents.mapNotNull { doc ->
            runCatching { parseBookingDocument(doc) }
                .onFailure { ex -> Log.e("RentalRepository", "Failed to parse booking ${doc.id}: ${ex.message}", ex) }
                .getOrNull()
        }.sortedByDescending { it.createdAt }
    }

    /** Real-time stream of bookings visible to Taker, Renter (owner), Admin, or Super Admin */
    fun observeBookingsForUser(user: UserProfile): Flow<List<BookingRequest>> =
        observeBookingsStateForUser(user).map { it.bookings }

    /** Real-time stream of all user profiles (Borrowers & Renters) awaiting Admin KYC approval */
    fun observePendingKycUsers(): Flow<List<UserProfile>> = callbackFlow {
        val registration = usersCollection
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val users = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(UserProfile::class.java)?.copy(uid = doc.id) }.getOrNull()
                }?.filter {
                    !it.isSuperAdmin && it.role != UserRole.SUPER_ADMIN && it.adminLevel != "MASTER_ROOT" &&
                    !it.isActuallyVerified && (it.kycStatus == "PENDING" || it.kycStatus == "RE_KYC_REQUIRED" || it.kycDocumentNumber.isNotBlank())
                }.orEmpty()
                trySend(users)
            }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of all registered platform users for Admin governance (Borrowers, Owners, Admins) */
    fun observeAllUsers(): Flow<List<UserProfile>> = callbackFlow {
        val registration = usersCollection.addSnapshotListener { snapshot, error ->
            if (error != null) {
                trySend(emptyList())
                return@addSnapshotListener
            }
            val users = snapshot?.documents?.mapNotNull { doc ->
                runCatching { doc.toObject(UserProfile::class.java)?.copy(uid = doc.id) }.getOrNull()
            }.orEmpty()
            trySend(users)
        }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of reviews for a specific item */
    fun observeReviewsForItem(itemId: String): Flow<List<ItemReview>> = callbackFlow {
        val registration = reviewsCollection
            .whereEqualTo("itemId", itemId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val reviews = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(ItemReview::class.java)?.copy(id = doc.id) }.getOrNull()
                }.orEmpty()
                trySend(reviews)
            }
        awaitClose { registration.remove() }
    }

    /** Bounded real-time stream of recent reviews (avoids unbounded collection scans) */
    fun observeAllReviews(limitCount: Long = 60L): Flow<List<ItemReview>> = callbackFlow {
        val registration = reviewsCollection
            .limit(limitCount)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val reviews = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(ItemReview::class.java)?.copy(id = doc.id) }.getOrNull()
                }.orEmpty()
                trySend(reviews)
            }
        awaitClose { registration.remove() }
    }

    /**
     * Real-time UID-scoped notification stream for any authenticated account
     * (email, phone, Google, Borrower, Owner, or Admin).
     * Uses deployed composite index (recipientUid ASC, timestamp DESC).
     */
    fun observeNotificationsForUid(uid: String, limitCount: Long = 50L): Flow<List<EmailNotification>> = callbackFlow {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val registration = notificationsCollection
            .whereEqualTo("recipientUid", cleanUid)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(limitCount)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("RentalRepository", "observeNotificationsForUid failed for uid=$cleanUid: ${error.message}", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(EmailNotification::class.java)?.copy(id = doc.id) }.getOrNull()
                }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Cursor-paginated fetch for older notification history belonging to the authenticated UID */
    suspend fun fetchOlderNotifications(
        uid: String,
        beforeTimestamp: Long,
        pageSize: Long = 25L
    ): Result<List<EmailNotification>> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotBlank()) { "Authentication required to load notifications." }
        val snap = notificationsCollection
            .whereEqualTo("recipientUid", cleanUid)
            .whereLessThan("timestamp", beforeTimestamp)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(pageSize)
            .get()
            .await()
        snap.documents.mapNotNull { doc ->
            runCatching { doc.toObject(EmailNotification::class.java)?.copy(id = doc.id) }.getOrNull()
        }
    }

    /** Backward-compatible wrapper routing UID lookups safely */
    fun observeNotificationsForUser(userUidOrEmail: String): Flow<List<EmailNotification>> {
        val clean = userUidOrEmail.trim()
        return if (clean.isNotBlank() && !clean.contains("@") && !clean.startsWith("+")) {
            observeNotificationsForUid(clean)
        } else {
            val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
            if (uid.isNotBlank()) observeNotificationsForUid(uid) else kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }

    /** Fresh single-record lookup for notification deep navigation; returns null when deleted and Failure on permission errors. */
    suspend fun fetchBookingById(bookingId: String): Result<BookingRequest?> = runCatching {
        val cleanId = bookingId.trim()
        if (cleanId.isBlank()) return@runCatching null
        val snap = bookingsCollection.document(cleanId).get().await()
        if (!snap.exists()) null else parseBookingDocument(snap)
    }

    suspend fun fetchItemById(itemId: String): Result<RentalItem?> = runCatching {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return@runCatching null
        val snap = itemsCollection.document(cleanId).get().await()
        if (!snap.exists()) null else parseRentalItemDoc(snap)
    }

    suspend fun fetchSupportTicketById(ticketId: String): Result<SupportTicket?> = runCatching {
        val cleanId = ticketId.trim()
        if (cleanId.isBlank()) return@runCatching null
        val snap = ticketsCollection.document(cleanId).get().await()
        if (!snap.exists()) null else snap.toObject(SupportTicket::class.java)?.copy(id = snap.id)
    }

    suspend fun fetchUserProfileById(uid: String): Result<UserProfile?> = runCatching {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) return@runCatching null
        val snap = usersCollection.document(cleanUid).get().await()
        if (!snap.exists()) null else snap.toObject(UserProfile::class.java)?.copy(uid = snap.id)
    }

    // ==========================================
    // ITEM MANAGEMENT (ADD / DELETE / APPROVE)
    // ==========================================

    suspend fun publishItem(
        owner: UserProfile,
        title: String,
        category: String,
        description: String,
        dailyRateInr: Int,
        securityDepositInr: Int,
        maxSupportedScope: GeoScope,
        imageUrls: List<String>,
        totalStock: Int = 1,
        underMaintenanceStock: Int = 0,
        damagedUnavailableStock: Int = 0,
        inventoryLocation: String = "",
        allowCustomerPickup: Boolean = true,
        allowVendorDelivery: Boolean = true,
        allowCourierDelivery: Boolean = true,
        maxVendorDeliveryDistanceKm: Double = 25.0,
        vendorDeliveryFeeInr: Int = 99,
        pickupAddress: String = "",
        pickupPinCode: String = "",
        serviceablePinCodes: List<String> = emptyList(),
        serviceableDistricts: List<String> = emptyList(),
        serviceableStates: List<String> = emptyList(),
        allowDistrictWideDelivery: Boolean = false,
        allowStateWideDelivery: Boolean = false,
        rentalSettings: ProductRentalSettings? = null,
        brand: String = "",
        model: String = "",
        condition: String = "GOOD",
        pricingUnit: String = "PER_DAY",
        city: String = "",
        state: String = "",
        pinCode: String = ""
    ): Result<Unit> = runCatching {
        val resolvedCity = city.trim().ifBlank { owner.city.trim() }
        val resolvedState = state.trim().ifBlank { owner.state.trim() }
        val resolvedPin = pinCode.trim().ifBlank { pickupPinCode.trim().ifBlank { owner.pinCode.trim() } }

        require(owner.uid.isNotBlank()) { "Authentication required to publish an asset." }
        require(title.trim().isNotBlank()) { "Listing title is required." }
        require(dailyRateInr >= 1) { "Rental rate must be at least ₹1." }

        val settingsMap = (rentalSettings ?: ProductRentalSettings()).let { s ->
            hashMapOf<String, Any>(
                "supportedDurationModes" to s.supportedDurationModes,
                "defaultDurationMode" to s.defaultDurationMode,
                "minimumDurationHours" to s.minimumDurationHours,
                "maximumDurationHours" to s.maximumDurationHours,
                "minimumPeriods" to s.minimumPeriods,
                "maximumPeriods" to s.maximumPeriods,
                "bufferHours" to s.bufferHours,
                "minimumAdvanceBookingHours" to s.minimumAdvanceBookingHours,
                "maximumAdvanceBookingDays" to s.maximumAdvanceBookingDays
            )
        }

        val cleanImages = imageUrls.map { it.trim() }.filter { it.isNotBlank() }
        val resolvedThumbs = cleanImages.mapNotNull { uploadedThumbnailByOriginalUrl[it] }

        val payload = hashMapOf<String, Any>(
            "title" to title.trim(),
            "category" to category.trim().ifBlank { "Electronics" },
            "brand" to brand.trim(),
            "model" to model.trim(),
            "condition" to condition.trim().ifBlank { "GOOD" },
            "description" to description.trim(),
            "pricingUnit" to pricingUnit.trim().ifBlank { "PER_DAY" },
            "dailyRateInr" to dailyRateInr,
            "securityDepositInr" to securityDepositInr.coerceAtLeast(0),
            "maxSupportedScope" to maxSupportedScope.name,
            "imageUrls" to cleanImages,
            "thumbnailUrl" to (resolvedThumbs.firstOrNull().orEmpty()),
            "thumbnailUrls" to resolvedThumbs,
            "city" to resolvedCity,
            "state" to resolvedState,
            "pinCode" to resolvedPin,
            "pickupPinCode" to pickupPinCode.trim().ifBlank { resolvedPin },
            "pickupAddress" to pickupAddress.trim().ifBlank { owner.address.trim() },
            "inventoryLocation" to inventoryLocation.trim().ifBlank { owner.address.trim().ifBlank { resolvedCity } },
            "totalStock" to totalStock.coerceAtLeast(1),
            "underMaintenanceStock" to underMaintenanceStock.coerceAtLeast(0),
            "damagedUnavailableStock" to damagedUnavailableStock.coerceAtLeast(0),
            "allowCustomerPickup" to allowCustomerPickup,
            "allowVendorDelivery" to allowVendorDelivery,
            "allowCourierDelivery" to allowCourierDelivery,
            "maxVendorDeliveryDistanceKm" to maxVendorDeliveryDistanceKm,
            "vendorDeliveryFeeInr" to vendorDeliveryFeeInr.coerceAtLeast(0),
            "serviceablePinCodes" to serviceablePinCodes.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableDistricts" to serviceableDistricts.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableStates" to serviceableStates.map { it.trim() }.filter { it.isNotBlank() },
            "allowDistrictWideDelivery" to allowDistrictWideDelivery,
            "allowStateWideDelivery" to allowStateWideDelivery,
            "rentalSettings" to settingsMap
        )

        try {
            val result = functions.getHttpsCallable("createRentalItem").call(payload).await()
            val responseMap = result.data as? Map<*, *>
            val success = responseMap?.get("success") as? Boolean ?: false
            if (!success) {
                throw IllegalStateException("Backend refused listing creation.")
            }
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Publish Rental Item",
                    throwable = fnEx,
                    targetUid = owner.uid,
                    functionName = "createRentalItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun updateRentalItem(
        itemId: String,
        title: String,
        category: String,
        description: String,
        dailyRateInr: Int,
        securityDepositInr: Int,
        maxSupportedScope: GeoScope,
        imageUrls: List<String>,
        totalStock: Int = 1,
        underMaintenanceStock: Int = 0,
        damagedUnavailableStock: Int = 0,
        inventoryLocation: String = "",
        inventoryStatus: String = "ACTIVE",
        allowCustomerPickup: Boolean = true,
        allowVendorDelivery: Boolean = true,
        allowCourierDelivery: Boolean = true,
        maxVendorDeliveryDistanceKm: Double = 25.0,
        vendorDeliveryFeeInr: Int = 99,
        pickupAddress: String = "",
        pickupPinCode: String = "",
        serviceablePinCodes: List<String> = emptyList(),
        serviceableDistricts: List<String> = emptyList(),
        serviceableStates: List<String> = emptyList(),
        allowDistrictWideDelivery: Boolean = false,
        allowStateWideDelivery: Boolean = false,
        rentalSettings: ProductRentalSettings? = null
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId.trim(),
            "title" to title.trim(),
            "category" to category.trim().ifBlank { "Electronics" },
            "description" to description.trim(),
            "dailyRateInr" to dailyRateInr,
            "securityDepositInr" to securityDepositInr.coerceAtLeast(0),
            "maxSupportedScope" to maxSupportedScope.name,
            "imageUrls" to imageUrls.map { it.trim() }.filter { it.isNotBlank() },
            "totalStock" to totalStock.coerceAtLeast(1),
            "underMaintenanceStock" to underMaintenanceStock.coerceAtLeast(0),
            "damagedUnavailableStock" to damagedUnavailableStock.coerceAtLeast(0),
            "inventoryLocation" to inventoryLocation.trim(),
            "inventoryStatus" to inventoryStatus.trim(),
            "allowCustomerPickup" to allowCustomerPickup,
            "allowVendorDelivery" to allowVendorDelivery,
            "allowCourierDelivery" to allowCourierDelivery,
            "maxVendorDeliveryDistanceKm" to maxVendorDeliveryDistanceKm,
            "vendorDeliveryFeeInr" to vendorDeliveryFeeInr.coerceAtLeast(0),
            "pickupAddress" to pickupAddress.trim(),
            "pickupPinCode" to pickupPinCode.trim(),
            "serviceablePinCodes" to serviceablePinCodes.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableDistricts" to serviceableDistricts.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableStates" to serviceableStates.map { it.trim() }.filter { it.isNotBlank() },
            "allowDistrictWideDelivery" to allowDistrictWideDelivery,
            "allowStateWideDelivery" to allowStateWideDelivery
        )
        if (rentalSettings != null) {
            payload["rentalSettings"] = hashMapOf(
                "supportedDurationModes" to rentalSettings.supportedDurationModes,
                "defaultDurationMode" to rentalSettings.defaultDurationMode,
                "minimumDurationHours" to rentalSettings.minimumDurationHours,
                "maximumDurationHours" to rentalSettings.maximumDurationHours,
                "minimumPeriods" to rentalSettings.minimumPeriods,
                "maximumPeriods" to rentalSettings.maximumPeriods,
                "bufferHours" to rentalSettings.bufferHours,
                "minimumAdvanceBookingHours" to rentalSettings.minimumAdvanceBookingHours,
                "maximumAdvanceBookingDays" to rentalSettings.maximumAdvanceBookingDays
            )
        }
        try {
            functions.getHttpsCallable("updateRentalItem").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Rental Item",
                    throwable = fnEx,
                    functionName = "updateRentalItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    private fun parseLifecycleSummaryMap(itemId: String, map: Map<*, *>, fallbackMessage: String = ""): ListingLifecycleSummary {
        fun intVal(key: String): Int = (map[key] as? Number)?.toInt() ?: 0
        return ListingLifecycleSummary(
            itemId = (map["itemId"] as? String)?.ifBlank { itemId } ?: itemId,
            activeBookingsCount = intVal("activeBookingsCount"),
            pendingRequestsCount = intVal("pendingRequestsCount"),
            completedBookingsCount = intVal("completedBookingsCount"),
            openDisputesCount = intVal("openDisputesCount"),
            outstandingPaymentsCount = intVal("outstandingPaymentsCount"),
            outstandingDepositsCount = intVal("outstandingDepositsCount"),
            outstandingSettlementsCount = intVal("outstandingSettlementsCount"),
            legalRetentionRecordsCount = intVal("legalRetentionRecordsCount"),
            totalBookingsCount = intVal("totalBookingsCount"),
            canPermanentlyDelete = map["canPermanentlyDelete"] as? Boolean ?: false,
            recommendedAction = (map["recommendedAction"] as? String)?.ifBlank { "SUSPEND" } ?: "SUSPEND",
            summaryReason = (map["summaryReason"] as? String)?.ifBlank { fallbackMessage } ?: fallbackMessage
        )
    }

    suspend fun getListingLifecycleSummaryBackend(itemId: String): Result<ListingLifecycleSummary> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        try {
            val result = functions.getHttpsCallable("getListingLifecycleSummary")
                .call(hashMapOf("itemId" to itemId.trim()))
                .await()
            val map = result.data as? Map<*, *>
                ?: throw IllegalStateException("Invalid lifecycle summary response from backend.")
            parseLifecycleSummaryMap(itemId.trim(), map)
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Load Listing Lifecycle Summary",
                    throwable = fnEx,
                    functionName = "getListingLifecycleSummary"
                ).userFriendlyMessage
            )
        }
    }

    suspend fun suspendRentalItem(
        itemId: String,
        reason: String,
        actor: UserProfile? = null
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        val cleanReason = reason.trim()
        require(cleanReason.length >= 5) { "Please provide a suspension reason (at least 5 characters)." }
        try {
            functions.getHttpsCallable("suspendListing")
                .call(hashMapOf("itemId" to itemId.trim(), "reason" to cleanReason))
                .await()
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Suspend Listing",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "suspendListing"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun reactivateRentalItem(
        itemId: String,
        reason: String = "Listing verified safe for marketplace reactivation.",
        actor: UserProfile? = null
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        try {
            functions.getHttpsCallable("reactivateListing")
                .call(hashMapOf("itemId" to itemId.trim(), "reason" to reason.trim()))
                .await()
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Reactivate Listing",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "reactivateListing"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun archiveRentalItem(
        itemId: String,
        reason: String,
        actor: UserProfile? = null
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        val cleanReason = reason.trim()
        require(cleanReason.length >= 5) { "Please provide an archive reason (at least 5 characters)." }
        try {
            functions.getHttpsCallable("archiveListing")
                .call(hashMapOf("itemId" to itemId.trim(), "reason" to cleanReason))
                .await()
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Archive Listing",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "archiveListing"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun deleteRentalItem(
        itemId: String,
        actor: UserProfile? = null,
        itemTitle: String = "",
        reason: String = ""
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        try {
            val payload = hashMapOf<String, Any>("itemId" to itemId.trim())
            if (reason.isNotBlank()) payload["reason"] = reason.trim()
            functions.getHttpsCallable("deleteRentalItem")
                .call(payload)
                .await()
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            if (fnEx is com.google.firebase.functions.FirebaseFunctionsException) {
                val detailsMap = fnEx.details as? Map<*, *>
                if (detailsMap != null && detailsMap["code"] == "LISTING_DELETION_BLOCKED") {
                    val msg = fnEx.message?.takeIf { it.isNotBlank() }
                        ?: "Permanent deletion is blocked while protected booking or financial records exist."
                    throw ListingDeletionBlockedException(
                        message = msg,
                        summary = parseLifecycleSummaryMap(itemId.trim(), detailsMap, msg)
                    )
                }
            }
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Delete Rental Item",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "deleteRentalItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun approveRentalItem(itemId: String, actor: UserProfile? = null, itemTitle: String = ""): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        try {
            functions.getHttpsCallable("approveListing")
                .call(hashMapOf("itemId" to itemId.trim()))
                .await()
            invalidateCatalogCache()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Approve Rental Listing",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "approveListing"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun rejectRentalItem(
        itemId: String,
        actor: UserProfile? = null,
        itemTitle: String = "",
        reason: String = "Listing did not meet RentSphere marketplace standards.",
        requestChanges: Boolean = false
    ): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId.trim(),
            "reason" to reason.trim().ifBlank { "Listing did not meet RentSphere marketplace standards." },
            "requestChanges" to requestChanges
        )
        try {
            functions.getHttpsCallable("rejectListing").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Reject Rental Listing",
                    throwable = fnEx,
                    targetUid = actor?.uid,
                    functionName = "rejectListing"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun suspendRentalItem(itemId: String, reason: String): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        functions.getHttpsCallable("suspendListing")
            .call(hashMapOf("itemId" to itemId.trim(), "reason" to reason.trim().ifBlank { "Listing suspended by governance." }))
            .await()
        Unit
    }

    suspend fun submitListingForReview(itemId: String): Result<Unit> = runCatching {
        require(itemId.isNotBlank()) { "itemId is required." }
        functions.getHttpsCallable("submitListingForReview")
            .call(hashMapOf("itemId" to itemId.trim()))
            .await()
        Unit
    }

    suspend fun banUser(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> =
        banPlatformAccount(
            targetUid = user.uid,
            reason = reason.trim().ifBlank { "Account suspended for community guideline violations" }
        )

    suspend fun unbanUser(user: UserProfile, actor: UserProfile? = null): Result<Unit> =
        reactivatePlatformAccount(
            targetUid = user.uid,
            reason = "Reinstated by Platform Governance"
        )

    // ==========================================
    // SUPER ADMIN AUDIT TRAIL & ADMIN MANAGEMENT
    // ==========================================

    /** Real-time stream of all admin activities for Super Super Admin audit tracking */
    fun observeAdminActivityLogs(): Flow<List<AdminActivityLog>> = callbackFlow {
        val registration = secureAuditLogsCollection
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(150)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Fallback to legacy collection if needed
                    adminLogsCollection
                        .orderBy("timestamp", Query.Direction.DESCENDING)
                        .limit(150)
                        .get()
                        .addOnSuccessListener { fallbackSnap ->
                            val list = fallbackSnap.documents.mapNotNull { doc ->
                                runCatching { doc.toObject(AdminActivityLog::class.java)?.copy(id = doc.id) }.getOrNull()
                            }
                            trySend(list)
                        }
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching {
                        val act = doc.getString("action") ?: ""
                        val adminEmail = doc.getString("adminEmail") ?: ""
                        val adminId = doc.getString("adminId") ?: ""
                        val adminRole = doc.getString("adminRole") ?: "ADMIN"
                        val details = doc.getString("details") ?: ""
                        val targetId = doc.getString("targetId") ?: ""
                        val targetType = doc.getString("targetType") ?: ""
                        val timestamp = doc.getLong("timestamp") ?: System.currentTimeMillis()
                        AdminActivityLog(
                            id = doc.id,
                            adminId = adminId,
                            adminName = adminEmail.substringBefore("@").replaceFirstChar { it.uppercase() },
                            adminEmail = adminEmail,
                            adminRole = adminRole,
                            action = act,
                            targetId = targetId,
                            targetName = targetId,
                            targetType = targetType,
                            details = details,
                            timestamp = timestamp
                        )
                    }.getOrNull()
                }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of all administrator accounts from adminUsers collection */
    fun observeAdminUsers(): Flow<List<AdminUserRecord>> = callbackFlow {
        val registration = adminUsersCollection
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(AdminUserRecord::class.java)?.copy(uid = doc.id) }.getOrNull()
                }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Secure server-side calculation of verified platform metrics with optional reporting period filter */
    suspend fun getAdminDashboardStats(
        startDateMs: Long = 0L,
        endDateMs: Long = 0L
    ): Result<AdminDashboardStats> = runCatching {
        val payload = hashMapOf<String, Any>()
        if (startDateMs > 0L) payload["startDateMs"] = startDateMs
        if (endDateMs > 0L) payload["endDateMs"] = endDateMs
        val callable = functions.getHttpsCallable("getAdminDashboard")
        val res = callable.call(payload).await()
        val data = res.getData() as? Map<*, *> ?: error("Invalid response from getAdminDashboard")
        val breakdown = (data["bookingStatusBreakdown"] as? Map<*, *>)
            ?.mapNotNull { (k, v) ->
                val key = k as? String ?: return@mapNotNull null
                val count = (v as? Number)?.toInt() ?: 0
                key to count
            }?.toMap() ?: emptyMap()

        AdminDashboardStats(
            totalVendors = (data["totalVendors"] as? Number)?.toInt() ?: 0,
            totalCustomers = (data["totalCustomers"] as? Number)?.toInt() ?: 0,
            totalStores = (data["totalStores"] as? Number)?.toInt() ?: 0,
            activeListings = (data["activeListings"] as? Number)?.toInt() ?: 0,
            pendingListings = (data["pendingListings"] as? Number)?.toInt() ?: 0,
            totalBookings = (data["totalBookings"] as? Number)?.toInt() ?: 0,
            activeBookings = (data["activeBookings"] as? Number)?.toInt() ?: 0,
            bookingStatusBreakdown = breakdown,
            pendingVendorApprovals = (data["pendingVendorApprovals"] as? Number)?.toInt() ?: 0,
            totalPlatformCommission = (data["totalPlatformCommission"] as? Number)?.toInt() ?: 0,
            grossBookingVolumePaise = (data["grossBookingVolumePaise"] as? Number)?.toLong() ?: 0L,
            platformRevenuePaise = (data["platformRevenuePaise"] as? Number)?.toLong() ?: 0L,
            totalRefundedPaise = (data["totalRefundedPaise"] as? Number)?.toLong() ?: 0L,
            pendingPaymentsCount = (data["pendingPaymentsCount"] as? Number)?.toInt() ?: 0,
            pendingPayouts = (data["pendingPayouts"] as? Number)?.toInt() ?: 0,
            openDisputes = (data["openDisputes"] as? Number)?.toInt() ?: 0,
            openSupportTickets = (data["openSupportTickets"] as? Number)?.toInt() ?: 0,
            securityAlertsCount = (data["securityAlertsCount"] as? Number)?.toInt() ?: 0,
            periodStartMs = (data["periodStartMs"] as? Number)?.toLong() ?: startDateMs,
            periodEndMs = (data["periodEndMs"] as? Number)?.toLong() ?: endDateMs,
            retrievedAt = (data["retrievedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    /** Super Admin provisions a new administrator account via trusted Cloud Function or direct dual-mode fallback */
    suspend fun createAdminViaCloudFunction(
        superAdminActor: UserProfile? = null,
        email: String,
        password: String,
        fullName: String,
        role: String,
        department: String = "",
        phone: String = "",
        city: String = "",
        state: String = "",
        assignedArea: String = "",
        documentType: String = "",
        documentNumber: String = "",
        documentImageUrl: String = "",
        permissions: List<String> = emptyList()
    ): Result<AdminUserRecord> = runCatching {
        val cleanEmail = email.trim().lowercase()
        val cleanName = fullName.trim()
        require(cleanEmail.isNotBlank()) { "Administrator email is required." }
        require(cleanName.isNotBlank()) { "Administrator full name is required." }
        require(password.length >= 6) { "Password must be at least 6 characters." }

        val callable = functions.getHttpsCallable("createAdmin")
        val payload = mapOf(
            "email" to cleanEmail,
            "password" to password,
            "fullName" to cleanName,
            "role" to role,
            "department" to department,
            "phone" to phone,
            "city" to city,
            "state" to state,
            "assignedArea" to assignedArea,
            "documentType" to documentType,
            "documentNumber" to documentNumber,
            "permissions" to permissions
        )
        try {
            val res = callable.call(payload).await()
            val data = res.getData() as? Map<*, *> ?: error("Invalid response from createAdmin")
            val adminMap = data["admin"] as? Map<*, *> ?: error("Admin data missing in response")
            AdminUserRecord(
                uid = adminMap["uid"] as? String ?: "",
                email = adminMap["email"] as? String ?: cleanEmail,
                fullName = adminMap["fullName"] as? String ?: cleanName,
                role = adminMap["role"] as? String ?: role,
                department = adminMap["department"] as? String ?: department,
                permissions = (adminMap["permissions"] as? List<*>)?.mapNotNull { it as? String } ?: permissions,
                status = adminMap["status"] as? String ?: "ACTIVE",
                mfaEnrolled = adminMap["mfaEnrolled"] as? Boolean ?: false,
                createdAt = (adminMap["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            )
        } catch (e: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Provision Administrator",
                    throwable = e,
                    functionName = "createAdmin"
                ).userFriendlyMessage
            )
        }
    }

    /** Super Admin suspends or reactivates an administrator account via trusted Cloud Function */
    suspend fun suspendAdminViaCloudFunction(
        targetUid: String,
        suspend: Boolean,
        reason: String
    ): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("suspendAdmin")
        val payload = mapOf(
            "targetUid" to cleanUid,
            "suspend" to suspend,
            "reason" to reason
        )
        try {
            callable.call(payload).await()
        } catch (e: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = if (suspend) "Suspend Administrator" else "Reactivate Administrator",
                throwable = e,
                targetUid = cleanUid,
                functionName = "suspendAdmin"
            )
            throw Exception(parsed.userFriendlyMessage)
        }
        Unit
    }

    /** Super Admin assigns an administrator role via trusted Cloud Function */
    suspend fun assignAdminRoleViaCloudFunction(
        targetUid: String,
        newRole: String,
        department: String = "",
        permissions: List<String> = emptyList(),
        assignedArea: String = ""
    ): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("assignAdminRole")
        val payload = hashMapOf<String, Any>(
            "targetUid" to cleanUid,
            "newRole" to newRole,
            "department" to department,
            "customPermissions" to permissions
        )
        if (assignedArea.isNotBlank()) {
            payload["assignedArea"] = assignedArea.trim()
        }
        try {
            callable.call(payload).await()
        } catch (e: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Assign Administrator Role",
                throwable = e,
                targetUid = cleanUid,
                functionName = "assignAdminRole"
            )
            throw Exception(parsed.userFriendlyMessage)
        }
        Unit
    }

    // =========================================================================
    // GLOBAL USER & ACCOUNT MANAGEMENT CLOUD FUNCTIONS (SUPER ADMIN ONLY)
    // =========================================================================

    suspend fun listPlatformAccounts(
        searchQuery: String = "",
        accountType: String = "all",
        status: String = "all",
        page: Int = 1,
        pageSize: Int = 50
    ): Result<List<PlatformAccountRecord>> = runCatching {
        val callable = functions.getHttpsCallable("listPlatformAccounts")
        val payload = mapOf(
            "searchQuery" to searchQuery,
            "accountType" to accountType,
            "status" to status,
            "page" to page,
            "pageSize" to pageSize
        )
        try {
            val result = callable.call(payload).await()
            val data = result.data as? Map<*, *>
            val accountsList = (data?.get("accounts") as? List<*>) ?: emptyList<Any>()

            accountsList.mapNotNull { item ->
                val m = item as? Map<*, *> ?: return@mapNotNull null
                PlatformAccountRecord(
                    uid = m["uid"] as? String ?: "",
                    fullName = m["fullName"] as? String ?: "",
                    email = m["email"] as? String ?: "",
                    phoneNumber = m["phoneNumber"] as? String ?: "",
                    accountType = m["accountType"] as? String ?: "customer",
                    status = m["status"] as? String ?: "ACTIVE",
                    kycStatus = m["kycStatus"] as? String ?: "NOT_SUBMITTED",
                    kycVerified = m["kycVerified"] as? Boolean ?: false,
                    role = m["role"] as? String ?: "TAKER",
                    city = m["city"] as? String ?: "Bengaluru",
                    state = m["state"] as? String ?: "Karnataka",
                    createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
                    updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L,
                    lastLoginAt = (m["lastLoginAt"] as? Number)?.toLong() ?: 0L,
                    isBanned = m["isBanned"] as? Boolean ?: false,
                    banReason = m["banReason"] as? String ?: "",
                    suspensionReason = m["suspensionReason"] as? String ?: ""
                )
            }
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "List Platform Accounts",
                throwable = fnEx,
                functionName = "listPlatformAccounts"
            )
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "listPlatformAccounts not deployed. Falling back to client-side users stream...")
                val snapshot = usersCollection.limit(100).get().await()
                snapshot.documents.mapNotNull { doc ->
                    val user = doc.toObject(UserProfile::class.java)?.copy(uid = doc.id) ?: return@mapNotNull null
                    PlatformAccountRecord(
                        uid = user.uid,
                        fullName = user.fullName,
                        email = user.phoneOrEmail.takeIf { it.contains("@") } ?: "",
                        phoneNumber = user.phoneOrEmail.takeUnless { it.contains("@") } ?: "",
                        accountType = if (user.isAdminOrSuper) "admin" else if (user.role == UserRole.RENTER) "vendor" else "customer",
                        status = if (user.isBanned) "BANNED" else "ACTIVE",
                        kycStatus = user.kycStatus,
                        kycVerified = user.isActuallyVerified,
                        role = user.role.name,
                        createdAt = user.kycSubmittedTimestamp,
                        lastLoginAt = 0L,
                        isBanned = user.isBanned
                    )
                }
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
        }
    }

    suspend fun getPlatformAccountDetails(targetUid: String): Result<PlatformAccountDetails> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("getPlatformAccountDetails")
        try {
            val result = callable.call(mapOf("targetUid" to cleanUid)).await()
            val data = result.data as? Map<*, *>
            val d = data?.get("details") as? Map<*, *> ?: error("Missing details in response")

            val summary = PlatformAccountRecord(
                uid = d["uid"] as? String ?: "",
                fullName = d["fullName"] as? String ?: "",
                email = d["email"] as? String ?: "",
                phoneNumber = d["phoneNumber"] as? String ?: "",
                accountType = d["accountType"] as? String ?: "customer",
                status = d["status"] as? String ?: "ACTIVE",
                kycStatus = d["kycStatus"] as? String ?: "NOT_SUBMITTED",
                kycVerified = d["kycVerified"] as? Boolean ?: false,
                role = d["role"] as? String ?: "TAKER",
                city = d["city"] as? String ?: "Bengaluru",
                state = d["state"] as? String ?: "Karnataka",
                createdAt = (d["createdAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L,
                lastLoginAt = (d["lastLoginAt"] as? Number)?.toLong() ?: 0L,
                isBanned = d["isBanned"] as? Boolean ?: false,
                banReason = d["banReason"] as? String ?: "",
                suspensionReason = d["suspensionReason"] as? String ?: ""
            )

            PlatformAccountDetails(
                summary = summary,
                authDisabled = d["authDisabled"] as? Boolean ?: false,
                emailVerified = d["emailVerified"] as? Boolean ?: false,
                customClaims = (d["customClaims"] as? Map<*, *>)?.entries?.associate { it.key.toString() to (it.value ?: "") } ?: emptyMap(),
                activeListingsCount = (d["activeListingsCount"] as? Number)?.toInt() ?: 0,
                activeBookingsCount = (d["activeBookingsCount"] as? Number)?.toInt() ?: 0,
                adminLevel = d["adminLevel"] as? String ?: "",
                adminPermissions = (d["adminPermissions"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                deletionState = d["deletionState"] as? String ?: ""
            )
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Inspect Account Details",
                throwable = fnEx,
                targetUid = cleanUid,
                functionName = "getPlatformAccountDetails"
            )
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "getPlatformAccountDetails not deployed. Querying users/$cleanUid directly...")
                val doc = usersCollection.document(cleanUid).get().await()
                val user = doc.toObject(UserProfile::class.java)?.copy(uid = doc.id)
                    ?: throw Exception(parsed.userFriendlyMessage)
                val summary = PlatformAccountRecord(
                    uid = user.uid,
                    fullName = user.fullName,
                    email = user.phoneOrEmail.takeIf { it.contains("@") } ?: "",
                    phoneNumber = user.phoneOrEmail.takeUnless { it.contains("@") } ?: "",
                    accountType = if (user.isAdminOrSuper) "admin" else if (user.role == UserRole.RENTER) "vendor" else "customer",
                    status = if (user.isBanned) "BANNED" else "ACTIVE",
                    kycStatus = user.kycStatus,
                    kycVerified = user.isActuallyVerified,
                    role = user.role.name,
                    createdAt = user.kycSubmittedTimestamp,
                    lastLoginAt = 0L,
                    isBanned = user.isBanned
                )
                PlatformAccountDetails(
                    summary = summary,
                    authDisabled = user.isBanned,
                    emailVerified = user.isActuallyVerified,
                    customClaims = emptyMap(),
                    activeListingsCount = 0,
                    activeBookingsCount = 0,
                    adminLevel = user.adminLevel,
                    adminPermissions = user.adminPermissions,
                    deletionState = ""
                )
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
        }
    }

    suspend fun suspendPlatformAccount(targetUid: String, reason: String): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("suspendPlatformAccount")
        val payload = mapOf("targetUid" to cleanUid, "reason" to reason)
        try {
            callable.call(payload).await()
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Suspend Platform Account",
                throwable = fnEx,
                targetUid = cleanUid,
                functionName = "suspendPlatformAccount"
            )
            throw Exception(parsed.userFriendlyMessage)
        }
        Unit
    }

    suspend fun banPlatformAccount(targetUid: String, reason: String): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("banPlatformAccount")
        val payload = mapOf("targetUid" to cleanUid, "reason" to reason)
        try {
            callable.call(payload).await()
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Ban Platform Account",
                throwable = fnEx,
                targetUid = cleanUid,
                functionName = "banPlatformAccount"
            )
            throw Exception(parsed.userFriendlyMessage)
        }
        Unit
    }

    suspend fun reactivatePlatformAccount(targetUid: String, reason: String = "Reactivated by Super Admin"): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("reactivatePlatformAccount")
        val payload = mapOf("targetUid" to cleanUid, "reason" to reason)
        try {
            callable.call(payload).await()
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Reactivate Platform Account",
                throwable = fnEx,
                targetUid = cleanUid,
                functionName = "reactivatePlatformAccount"
            )
            throw Exception(parsed.userFriendlyMessage)
        }
        Unit
    }

    suspend fun recordAdminActivity(
        adminActor: UserProfile,
        action: String,
        targetId: String = "",
        targetName: String = "",
        targetType: String = "",
        details: String = ""
    ) = runCatching {
        // Privileged audit logs are strictly server-generated inside Cloud Functions (adminAuditLogs).
        // Client-side direct writes to audit collections are prohibited by firestore.rules.
        Log.d("RentSphereAudit", "Server-audited action=$action actor=${adminActor.uid} target=$targetType/$targetId ($targetName): $details")
    }

    suspend fun updateAdminPermissions(
        adminActor: UserProfile,
        targetAdmin: UserProfile,
        permissions: List<String>,
        adminLevel: String,
        assignedArea: String = targetAdmin.assignedArea
    ): Result<Unit> {
        val cleanArea = assignedArea.trim().ifBlank { targetAdmin.city.ifBlank { targetAdmin.state } }
        val roleKey = when (adminLevel.lowercase()) {
            "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
            "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
            "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
            "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
            "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
            "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
            "support_agent" -> AdminSystemRole.SUPPORT_AGENT
            "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
            else -> AdminSystemRole.PLATFORM_ADMIN
        }
        return assignAdminRoleViaCloudFunction(
            targetUid = targetAdmin.uid,
            newRole = roleKey,
            permissions = permissions,
            assignedArea = cleanArea
        )
    }

    suspend fun createAdminWithKyc(
        superAdminActor: UserProfile,
        fullName: String,
        email: String,
        password: String,
        phone: String,
        city: String,
        state: String,
        documentType: String,
        documentNumber: String,
        documentImageUrl: String,
        permissions: List<String>,
        level: String,
        assignedArea: String = ""
    ): Result<UserProfile> = runCatching {
        val roleKey = when (level.lowercase()) {
            "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
            "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
            "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
            "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
            "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
            "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
            "support_agent" -> AdminSystemRole.SUPPORT_AGENT
            "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
            else -> AdminSystemRole.PLATFORM_ADMIN
        }
        val created = createAdminViaCloudFunction(
            superAdminActor = superAdminActor,
            email = email,
            password = password,
            fullName = fullName,
            role = roleKey,
            phone = phone,
            city = city,
            state = state,
            assignedArea = assignedArea,
            documentType = documentType,
            documentNumber = documentNumber,
            documentImageUrl = documentImageUrl,
            permissions = permissions
        ).getOrThrow()

        UserProfile(
            uid = created.uid,
            fullName = created.fullName,
            phoneOrEmail = created.email,
            role = UserRole.ADMIN,
            city = city.trim(),
            state = state.trim(),
            assignedArea = assignedArea.trim(),
            kycVerified = true,
            kycStatus = "VERIFIED",
            adminPermissions = created.permissions,
            adminLevel = created.role.uppercase()
        )
    }

    suspend fun createUserAccount(
        adminActor: UserProfile,
        fullName: String,
        email: String,
        password: String,
        phone: String,
        role: UserRole,
        city: String,
        state: String,
        address: String = "",
        isKycVerified: Boolean = false
    ): Result<UserProfile> = runCatching {
        require(adminActor.isAdminOrSuper) {
            "Unauthorized: Only platform administrators can provision user accounts."
        }
        val cleanEmail = email.trim().lowercase()
        val cleanName = fullName.trim()
        require(cleanName.isNotBlank()) { "User full name is required." }
        require(cleanEmail.isNotBlank()) { "User email is required." }
        require(password.length >= 6) { "Password must be at least 6 characters." }

        val targetRole = if (role == UserRole.RENTER) UserRole.RENTER else UserRole.TAKER
        val accountType = if (targetRole == UserRole.RENTER) "vendor" else "customer"

        val callable = functions.getHttpsCallable("createPlatformUserAccount")
        val payload = mapOf(
            "email" to cleanEmail,
            "password" to password,
            "fullName" to cleanName,
            "role" to targetRole.name,
            "phone" to phone.trim(),
            "city" to city.trim(),
            "state" to state.trim(),
            "address" to address.trim(),
            "kycVerified" to isKycVerified
        )
        val res = try {
            callable.call(payload).await()
        } catch (cfError: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Create Platform User Account",
                    throwable = cfError,
                    functionName = "createPlatformUserAccount"
                ).userFriendlyMessage
            )
        }
        val data = res.getData() as? Map<*, *>
        val userMap = data?.get("user") as? Map<*, *>
            ?: throw IllegalStateException("Backend did not return created user profile.")

        UserProfile(
            uid = userMap["uid"] as? String ?: "",
            fullName = userMap["fullName"] as? String ?: cleanName,
            email = cleanEmail,
            phoneOrEmail = cleanEmail,
            phoneNumber = phone.trim(),
            role = targetRole,
            accountType = accountType,
            status = "ACTIVE",
            city = city.trim(),
            state = state.trim(),
            address = address.trim(),
            kycVerified = isKycVerified,
            kycStatus = if (isKycVerified) "VERIFIED" else "NOT_SUBMITTED",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun promoteUserToAdmin(
        adminActor: UserProfile,
        targetUser: UserProfile,
        permissions: List<String>,
        level: String
    ): Result<Unit> = runCatching {
        val cleanUid = targetUser.uid.trim()
        require(cleanUid.isNotBlank()) {
            "Target user UID is missing. Cannot promote user without a valid Firebase UID."
        }
        val roleKey = when (level.lowercase()) {
            "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
            "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
            "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
            "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
            "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
            "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
            "support_agent" -> AdminSystemRole.SUPPORT_AGENT
            "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
            else -> AdminSystemRole.PLATFORM_ADMIN
        }
        assignAdminRoleViaCloudFunction(
            targetUid = cleanUid,
            newRole = roleKey,
            permissions = permissions
        ).getOrThrow()
    }

    suspend fun demoteAdminToUser(
        adminActor: UserProfile,
        targetAdmin: UserProfile
    ): Result<Unit> = runCatching {
        val cleanUid = targetAdmin.uid.trim()
        require(cleanUid.isNotBlank()) { "Target administrator UID is required." }
        try {
            functions.getHttpsCallable("demoteAdmin")
                .call(hashMapOf("targetUid" to cleanUid, "reason" to "Revoked by Super Admin"))
                .await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Demote Administrator",
                    throwable = fnEx,
                    targetUid = cleanUid,
                    functionName = "demoteAdmin"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun banAdmin(
        adminActor: UserProfile,
        targetAdmin: UserProfile,
        reason: String
    ): Result<Unit> = suspendAdminViaCloudFunction(
        targetUid = targetAdmin.uid,
        suspend = true,
        reason = reason.trim().ifBlank { "Suspended by Super Admin" }
    )

    suspend fun unbanAdmin(
        adminActor: UserProfile,
        targetAdmin: UserProfile
    ): Result<Unit> = suspendAdminViaCloudFunction(
        targetUid = targetAdmin.uid,
        suspend = false,
        reason = "Reinstated by Super Admin"
    )

    suspend fun updateUserLocation(
        uid: String,
        city: String,
        state: String,
        latitude: Double,
        longitude: Double,
        pinCode: String = "",
        district: String = ""
    ): Result<Unit> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotBlank()) { "User UID is required." }
        val updates = mutableMapOf<String, Any>(
            "city" to city.trim(),
            "state" to state.trim(),
            "latitude" to latitude,
            "longitude" to longitude,
            "updatedAt" to System.currentTimeMillis()
        )
        if (pinCode.isNotBlank()) updates["pinCode"] = pinCode.trim()
        if (district.isNotBlank()) updates["district"] = district.trim()
        usersCollection.document(cleanUid).update(updates).await()
        Unit
    }

    // ==========================================
    // ROOT COMPLETE CONTROL (SUPER SUPER ADMIN)
    // ==========================================

    suspend fun editUserProfileSuperAdmin(
        superAdminActor: UserProfile,
        targetUid: String,
        fullName: String,
        phoneOrEmail: String,
        role: UserRole,
        city: String,
        state: String,
        assignedArea: String,
        kycStatus: String,
        adminLevel: String,
        adminPermissions: List<String>
    ): Result<Unit> = runCatching {
        if (role == UserRole.ADMIN) {
            val roleKey = when (adminLevel.lowercase()) {
                "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
                "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
                "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
                "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
                "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
                "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
                "support_agent" -> AdminSystemRole.SUPPORT_AGENT
                "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
                else -> AdminSystemRole.PLATFORM_ADMIN
            }
            assignAdminRoleViaCloudFunction(
                targetUid = targetUid,
                newRole = roleKey,
                permissions = adminPermissions,
                assignedArea = assignedArea
            ).getOrThrow()
        }
        if (kycStatus == "VERIFIED") {
            functions.getHttpsCallable("reviewKyc")
                .call(hashMapOf("targetUid" to targetUid, "decision" to "APPROVE", "forceOverride" to true))
                .await()
        }
        Unit
    }

    suspend fun deleteUserAccount(
        superAdminActor: UserProfile,
        targetUser: UserProfile,
        reason: String = "Permanently deleted by Super Admin from Root Console"
    ): Result<Unit> = runCatching {
        val cleanTargetUid = targetUser.uid.trim()
        require(cleanTargetUid.isNotBlank()) {
            "Target account UID is missing. Cannot delete account without a valid Firebase UID."
        }
        require(cleanTargetUid != superAdminActor.uid) {
            "Self-deletion blocked: You cannot delete your own Super Admin account."
        }

        val payload = hashMapOf(
            "targetUid" to cleanTargetUid,
            "reason" to reason
        )

        try {
            val result = functions.getHttpsCallable("deleteAdminAccount")
                .call(payload)
                .await()

            val responseMap = result.data as? Map<*, *>
            val success = responseMap?.get("success") as? Boolean ?: true
            if (!success) {
                val errMsg = responseMap?.get("message") as? String ?: "Failed to delete administrator account"
                throw Exception(errMsg)
            }
        } catch (fnEx: Exception) {
            val parsedError = RentSphereErrorHandler.parseAndLog(
                operationName = "Delete Account Permanently",
                throwable = fnEx,
                targetUid = cleanTargetUid,
                functionName = "deleteAdminAccount"
            )
            throw Exception(parsedError.userFriendlyMessage)
        }
    }

    /**
     * User updates their own profile details: full name, phone, email, location, address, bio, photoUrl.
     * Guards against altering administrative roles or permissions.
     */
    suspend fun updateUserProfile(
        uid: String,
        fullName: String,
        phoneNumber: String,
        email: String,
        city: String,
        state: String,
        address: String = "",
        bio: String = "",
        photoUrl: String = "",
        pinCode: String = "",
        district: String = ""
    ): Result<Unit> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotBlank()) { "User UID cannot be blank." }
        val cleanName = fullName.trim()
        require(cleanName.isNotBlank()) { "Full name cannot be empty." }

        val cleanPin = pinCode.trim()
        require(cleanPin.isEmpty() || cleanPin.matches(Regex("^[1-9][0-9]{5}$"))) {
            "PIN code must be a valid 6-digit Indian postal code."
        }

        val payload = hashMapOf<String, Any>(
            "fullName" to cleanName,
            "city" to city.trim(),
            "district" to district.trim(),
            "state" to state.trim(),
            "pinCode" to cleanPin,
            "address" to address.trim(),
            "bio" to bio.trim(),
            "photoUrl" to photoUrl.trim()
        )

        try {
            functions.getHttpsCallable("updateUserProfile").call(payload).await()
        } catch (fnEx: Exception) {
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND
            if (!isNotDeployed) {
                throw Exception(
                    RentSphereErrorHandler.parseAndLog(
                        operationName = "Update User Profile",
                        throwable = fnEx,
                        targetUid = cleanUid,
                        functionName = "updateUserProfile"
                    ).userFriendlyMessage
                )
            }
            val updates = mutableMapOf<String, Any>(
                "fullName" to cleanName,
                "city" to city.trim(),
                "district" to district.trim(),
                "state" to state.trim(),
                "pinCode" to cleanPin,
                "address" to address.trim(),
                "bio" to bio.trim(),
                "updatedAt" to System.currentTimeMillis()
            )
            if (photoUrl.isNotBlank()) {
                updates["photoUrl"] = photoUrl.trim()
            }
            usersCollection.document(cleanUid).update(updates).await()
        }

        // Sync with Firebase Auth user profile if photo or display name updated
        try {
            val currentUser = FirebaseAuth.getInstance().currentUser
            if (currentUser != null && currentUser.uid == cleanUid) {
                val profileUpdates = UserProfileChangeRequest.Builder()
                    .setDisplayName(cleanName)
                if (photoUrl.isNotBlank()) {
                    profileUpdates.setPhotoUri(Uri.parse(photoUrl.trim()))
                }
                currentUser.updateProfile(profileUpdates.build()).await()
            }
        } catch (e: Exception) {
            Log.w("RentSphereProfile", "Auth displayName update warning: ${e.message}")
        }
    }

    suspend fun updateNotificationPreferences(
        user: UserProfile,
        preferences: Map<String, Boolean>
    ): Result<Unit> = runCatching {
        val cleanUid = user.uid.trim()
        require(cleanUid.isNotBlank()) { "Sign in to update notification preferences." }
        val payload = hashMapOf<String, Any>(
            "fullName" to user.fullName.ifBlank { "RentSphere Member" },
            "city" to user.city,
            "district" to user.district,
            "state" to user.state,
            "pinCode" to user.pinCode,
            "address" to user.address,
            "bio" to user.bio,
            "notificationPreferences" to mapOf(
                "booked" to (preferences["booked"] ?: true),
                "approved" to (preferences["approved"] ?: true),
                "delivered" to (preferences["delivered"] ?: true),
                "rejected" to (preferences["rejected"] ?: true)
            )
        )
        functions.getHttpsCallable("updateUserProfile").call(payload).await()
        Unit
    }

    /**
     * Deletes/closes own account via backend Cloud Function `requestAccountDeletion`.
     * - Backend verifies caller identity & rejects accounts with active rentals, held deposits, or open disputes.
     * - Unpublishes listings, deletes Firebase Auth credentials, scrubs non-essential profile PII,
     *   writes `accountDeletionRequests` + `adminAuditLogs`, and retains only legally mandated records.
     * - Signs user out of current local session.
     */
    suspend fun deleteOwnAccount(
        currentUser: UserProfile,
        reason: String = "Self-deletion requested by user from Account Settings"
    ): Result<Unit> = runCatching {
        require(currentUser.role != UserRole.SUPER_ADMIN && currentUser.adminLevel != "MASTER_ROOT") {
            "Master Super Admin account cannot be deleted from personal settings. Use Root Master console."
        }
        val cleanUid = currentUser.uid.trim()
        require(cleanUid.isNotBlank()) { "Invalid user account identifier." }

        val payload = hashMapOf<String, Any>(
            "reason" to reason.trim().ifBlank { "User requested in-app account deletion" },
            "channel" to "IN_APP"
        )
        try {
            val result = functions.getHttpsCallable("requestAccountDeletion")
                .call(payload)
                .await()
            val responseMap = result.data as? Map<*, *>
            val success = responseMap?.get("success") as? Boolean ?: false
            if (!success) {
                throw IllegalStateException("Account deletion request was rejected by server.")
            }
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Request Account Deletion",
                    throwable = fnEx,
                    targetUid = cleanUid,
                    functionName = "requestAccountDeletion"
                ).userFriendlyMessage
            )
        }

        FirebaseAuth.getInstance().signOut()
        Unit
    }

    suspend fun forceVerifyUserKyc(
        superAdminActor: UserProfile,
        targetUser: UserProfile
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can force-verify KYC."
        }
        val payload = hashMapOf<String, Any>(
            "targetUid" to targetUser.uid,
            "decision" to "APPROVE",
            "forceOverride" to true
        )
        functions.getHttpsCallable("reviewKyc").call(payload).await()
        Unit
    }

    suspend fun editRentalItemSuperAdmin(
        superAdminActor: UserProfile,
        itemId: String,
        title: String,
        category: String,
        description: String,
        dailyRate: Int,
        securityDeposit: Int,
        maxSupportedScope: GeoScope,
        city: String
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin has root edit authority for catalog items."
        }
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId.trim(),
            "title" to title.trim(),
            "category" to category.trim(),
            "description" to description.trim(),
            "dailyRateInr" to dailyRate,
            "securityDepositInr" to securityDeposit,
            "maxSupportedScope" to maxSupportedScope.name,
            "city" to city.trim(),
            "reason" to "Super Admin catalog correction"
        )
        functions.getHttpsCallable("updateRentalItem").call(payload).await()
        Unit
    }

    suspend fun overrideBookingStatusSuperAdmin(
        superAdminActor: UserProfile,
        booking: BookingRequest,
        newStatus: BookingStatus,
        notes: String = ""
    ): Result<Unit> = runCatching {
        val targetStatus = if (newStatus == BookingStatus.COMPLETED_RETURNED) "COMPLETED" else newStatus.name
        val payload = hashMapOf<String, Any>(
            "bookingId" to booking.id,
            "targetStatus" to targetStatus,
            "reason" to notes.trim().ifBlank { "Super Admin governance status override" }
        )
        try {
            functions.getHttpsCallable("adminOverrideBookingStatus").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Override Booking Status",
                    throwable = fnEx,
                    functionName = "adminOverrideBookingStatus"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun deleteBookingSuperAdmin(
        superAdminActor: UserProfile,
        bookingId: String,
        itemTitle: String
    ): Result<Unit> = runCatching {
        // Financial & audit policy: bookings are immutable historical records; cancel via backend instead of deleting
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId,
            "targetStatus" to "CANCELLED",
            "reason" to "Archived/cancelled via Super Admin root governance for \"$itemTitle\""
        )
        try {
            functions.getHttpsCallable("adminOverrideBookingStatus").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Cancel Booking (Super Admin)",
                    throwable = fnEx,
                    functionName = "adminOverrideBookingStatus"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun dispatchPlatformBroadcast(
        superAdminActor: UserProfile,
        title: String,
        message: String,
        recipientEmails: List<String>
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can dispatch platform broadcasts."
        }
        for (email in recipientEmails.distinct()) {
            if (email.isNotBlank()) {
                dispatchNotification(
                    recipientEmail = email,
                    subject = title,
                    body = message,
                    eventType = "SYSTEM_BROADCAST"
                )
            }
        }
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "PLATFORM_BROADCAST",
            targetId = "GLOBAL",
            targetName = "All Users",
            targetType = "SYSTEM",
            details = "Dispatched global broadcast \"$title\" to ${recipientEmails.size} recipients"
        )
    }

    // ==========================================
    // NOTIFICATION & OWNER RESOLUTION
    // ==========================================

    private suspend fun resolveOwnerEmail(booking: BookingRequest): String {
        if (booking.ownerEmail.isNotBlank()) return booking.ownerEmail.trim().lowercase()
        if (booking.ownerId.isNotBlank()) {
            return runCatching {
                usersCollection.document(booking.ownerId).get().await().getString("phoneOrEmail")?.trim()?.lowercase() ?: ""
            }.getOrDefault("")
        }
        return ""
    }

    // ==========================================
    // BOOKING LIFECYCLE & IN-APP NOTIFICATIONS (BACKEND ENGINE)
    // ==========================================

    suspend fun createBooking(
        taker: UserProfile,
        item: RentalItem,
        scope: GeoScope,
        durationDays: Int,
        delayStartDays: Int = 0,
        deliveryPartner: DeliveryPartner? = null,
        durationMode: String = "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: Int = durationDays,
        requestedStartTimestamp: Long = 0L,
        requestedEndTimestamp: Long = 0L,
        returnMethod: String = "VENDOR_PICKUP",
        paymentMethod: String = if (scope == GeoScope.HYPER_LOCAL) "CASH_ON_DELIVERY" else "ONLINE_ESCROW",
        quantity: Int = 1,
        deliveryMethodOverride: String? = null,
        destinationPinOverride: String? = null,
        requirePaymentBeforeApproval: Boolean = false,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<BookingRequest> = runCatching {
        require(taker.uid.isNotBlank()) { "Sign in to create a booking." }
        val normalizedMode = durationMode.trim().lowercase()
        val now = System.currentTimeMillis()
        val computedStart = if (requestedStartTimestamp > 0L) requestedStartTimestamp
        else now + (delayStartDays.coerceAtLeast(0) * 24L * 3600L * 1000L)
        val computedEnd = if (normalizedMode == "fixed_date_time" && requestedEndTimestamp > computedStart) {
            requestedEndTimestamp
        } else {
            computedStart + (numberOfPeriods.coerceAtLeast(1) * 24L * 3600L * 1000L)
        }

        val deliveryMethodStr = deliveryMethodOverride?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: when {
            scope == GeoScope.HYPER_LOCAL && item.allowCustomerPickup -> "CUSTOMER_PICKUP"
            item.allowVendorDelivery -> "VENDOR_DELIVERY"
            else -> "COURIER_DELIVERY"
        }

        val payload = hashMapOf<String, Any>(
            "itemId" to item.id,
            "durationMode" to normalizedMode,
            "requestedStartAt" to computedStart,
            "requestedEndAt" to computedEnd,
            "numberOfPeriods" to numberOfPeriods.coerceAtLeast(1),
            "selectedScope" to scope.name,
            "deliveryMethod" to deliveryMethodStr,
            "returnMethod" to returnMethod.trim().lowercase(),
            "paymentMethod" to paymentMethod.trim().uppercase(),
            "requirePaymentBeforeApproval" to requirePaymentBeforeApproval,
            "destinationPinCode" to (destinationPinOverride?.trim()?.ifBlank { null } ?: taker.pinCode.trim()),
            "customerDistrict" to taker.district.ifBlank { taker.city },
            "customerState" to taker.state,
            "customerLat" to taker.latitude,
            "customerLon" to taker.longitude,
            "quantity" to quantity.coerceAtLeast(1),
            "idempotencyKey" to idempotencyKey
        )
        if (deliveryPartner != null) {
            payload["deliveryPartner"] = deliveryPartner.name
        }

        val bookingId: String
        val statusStr: String
        val serverGrandTotalPaise: Long
        val serverDepositPaise: Long
        val serverSubtotalPaise: Long
        val serverDeliveryPaise: Long
        val serverTaxPaise: Long
        val serverDurationMs: Long
        val serverResId: String
        val serverResExpiresAt: Long

        try {
            val result = functions.getHttpsCallable("createRentalBooking").call(payload).await()
            val responseMap = result.data as? Map<*, *>
            val bookingMap = responseMap?.get("booking") as? Map<*, *>
            val pricingMap = bookingMap?.get("pricingSnapshot") as? Map<*, *>

            bookingId = (responseMap?.get("bookingId") as? String)
                ?: (bookingMap?.get("id") as? String)
                ?: UUID.randomUUID().toString()
            statusStr = (bookingMap?.get("status") as? String) ?: "PENDING_APPROVAL"
            serverSubtotalPaise = (pricingMap?.get("rentalChargePaise") as? Number)?.toLong() ?: 0L
            serverDepositPaise = (pricingMap?.get("securityDepositPaise") as? Number)?.toLong() ?: (item.securityDepositInr * 100L)
            serverDeliveryPaise = (pricingMap?.get("deliveryFeePaise") as? Number)?.toLong() ?: 0L
            serverTaxPaise = (pricingMap?.get("taxesPaise") as? Number)?.toLong() ?: 0L
            serverGrandTotalPaise = (pricingMap?.get("grandTotalPaise") as? Number)?.toLong() ?: 0L
            serverDurationMs = (bookingMap?.get("rentalDurationMs") as? Number)?.toLong() ?: (computedEnd - computedStart)
            serverResId = (bookingMap?.get("reservationId") as? String) ?: bookingId
            serverResExpiresAt = (bookingMap?.get("reservationExpiresAt") as? Number)?.toLong() ?: 0L
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Create Rental Booking",
                    throwable = fnEx,
                    targetUid = taker.uid,
                    functionName = "createRentalBooking"
                ).userFriendlyMessage
            )
        }

        val parsedStatus = runCatching { BookingStatus.valueOf(statusStr) }.getOrDefault(BookingStatus.PENDING_APPROVAL)
        BookingRequest(
            id = bookingId,
            itemId = item.id,
            itemTitle = item.title,
            takerId = taker.uid,
            takerName = taker.fullName.ifBlank { taker.effectiveEmail },
            takerEmail = taker.effectiveEmail.lowercase(),
            ownerId = item.ownerId,
            ownerEmail = item.ownerEmail.lowercase(),
            selectedScope = scope,
            durationDays = numberOfPeriods,
            startDateDelayDays = delayStartDays,
            deliveryPartner = deliveryPartner,
            rentalSubtotalInr = (serverSubtotalPaise / 100L).toInt(),
            logisticsFeeInr = (serverDeliveryPaise / 100L).toInt(),
            refundableDepositInr = (serverDepositPaise / 100L).toInt(),
            status = parsedStatus,
            durationMode = durationMode,
            numberOfPeriods = numberOfPeriods,
            requestedStartTimestamp = computedStart,
            requestedEndTimestamp = computedEnd,
            agreedDurationMs = serverDurationMs,
            pricingSnapshot = BookingPricingSnapshot(
                durationMode = normalizedMode,
                agreedDurationMs = serverDurationMs,
                numberOfPeriods = numberOfPeriods,
                rentalChargePaise = serverSubtotalPaise,
                securityDepositPaise = serverDepositPaise,
                deliveryFeePaise = serverDeliveryPaise,
                taxesPaise = serverTaxPaise,
                grandTotalPaise = serverGrandTotalPaise
            ),
            returnMethod = returnMethod,
            paymentMethod = paymentMethod,
            quantity = quantity,
            reservationId = serverResId,
            reservationExpiresAt = serverResExpiresAt
        )
    }

    suspend fun approveBooking(booking: BookingRequest): Result<Unit> = runCatching {
        require(booking.id.isNotBlank()) { "Booking ID is required." }
        try {
            functions.getHttpsCallable("approveRentalBooking")
                .call(hashMapOf("bookingId" to booking.id))
                .await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Approve Rental Booking",
                    throwable = fnEx,
                    targetUid = booking.ownerId,
                    functionName = "approveRentalBooking"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun declineBooking(booking: BookingRequest, reason: String): Result<Unit> = runCatching {
        require(booking.id.isNotBlank()) { "Booking ID is required." }
        val cleanReason = reason.trim().ifBlank { "Owner unavailable for requested dates" }
        try {
            functions.getHttpsCallable("declineRentalBooking")
                .call(hashMapOf("bookingId" to booking.id, "reason" to cleanReason))
                .await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Decline Rental Booking",
                    throwable = fnEx,
                    targetUid = booking.ownerId,
                    functionName = "declineRentalBooking"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun cancelBooking(bookingId: String, reason: String): Result<Unit> = runCatching {
        require(bookingId.isNotBlank()) { "Booking ID is required." }
        functions.getHttpsCallable("cancelRentalBooking")
            .call(hashMapOf("bookingId" to bookingId.trim(), "reason" to reason.trim().ifBlank { "Cancelled by user" }))
            .await()
        Unit
    }

    suspend fun getBookingTimelineBackend(bookingId: String): Result<List<Map<String, Any>>> = runCatching {
        require(bookingId.isNotBlank()) { "Booking ID is required." }
        val result = functions.getHttpsCallable("getBookingTimeline")
            .call(hashMapOf("bookingId" to bookingId.trim()))
            .await()
        val dataMap = result.data as? Map<*, *>
        @Suppress("UNCHECKED_CAST")
        (dataMap?.get("events") as? List<Map<String, Any>>) ?: emptyList()
    }

    suspend fun verifyHandoverOtp(booking: BookingRequest, enteredOtp: String): Result<Boolean> =
        runCatching {
            val trimmed = enteredOtp.trim()
            require(trimmed.isNotBlank()) { "OTP cannot be empty." }
            when (booking.status) {
                BookingStatus.APPROVED_AWAITING_PICKUP, BookingStatus.READY_FOR_HANDOVER -> {
                    val res = verifyHandoverOtpBackend(booking.id, trimmed).getOrThrow()
                    res["verified"] as? Boolean ?: false
                }
                BookingStatus.ACTIVE_IN_USE,
                BookingStatus.RETURN_REQUESTED,
                BookingStatus.RETURN_SCHEDULED,
                BookingStatus.RETURN_IN_TRANSIT -> {
                    val returnReqId = booking.activeReturnRequestId?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("No active return request found. Ask borrower or owner to initiate return request first.")
                    val res = verifyReturnOtpBackend(returnReqId, trimmed).getOrThrow()
                    res["verified"] as? Boolean ?: false
                }
                else -> false
            }
        }

    // ==========================================
    // EXTENSION & DELAYS
    // ==========================================

    suspend fun extendRentalDuration(
        booking: BookingRequest,
        extraDays: Int,
        dailyRate: Int = 0
    ): Result<Unit> = runCatching {
        require(extraDays in 1..30) { "Extension must be between 1 and 30 days." }
        try {
            functions.getHttpsCallable("extendRental")
                .call(hashMapOf("bookingId" to booking.id, "extraDays" to extraDays))
                .await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Extend Rental Duration",
                    throwable = fnEx,
                    targetUid = booking.takerId,
                    functionName = "extendRental"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun assignReturnDeliveryPartner(
        bookingId: String,
        partner: DeliveryPartner,
        manualTrackingId: String = ""
    ): Result<String> = runCatching {
        updateDeliveryTrackingBackend(
            bookingId = bookingId,
            deliveryStatus = "RETURN_PICKUP_SCHEDULED",
            assignedPartnerName = partner.displayName,
            trackingId = manualTrackingId.trim()
        ).getOrThrow()
        manualTrackingId.trim().ifBlank { "Manual status (${partner.displayName})" }
    }

    // ==========================================
    // EARLY RETURN & RECENT IMAGE VERIFICATION
    // ==========================================

    suspend fun requestEarlyReturn(
        booking: BookingRequest,
        notes: String,
        proofImageUrl: String?
    ): Result<Unit> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to booking.id,
            "returnMethod" to booking.returnMethod.lowercase().ifBlank { "vendor_pickup" },
            "customerNotes" to listOfNotNull(
                notes.trim().takeIf { it.isNotBlank() },
                proofImageUrl?.trim()?.takeIf { it.isNotBlank() }?.let { "Proof: $it" }
            ).joinToString(" • "),
            "pickupLocation" to booking.deliveryAddress.ifBlank { "Borrower Address" }
        )
        try {
            functions.getHttpsCallable("requestReturn").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Request Return",
                    throwable = fnEx,
                    targetUid = booking.takerId,
                    functionName = "requestReturn"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun requestRecentItemPhoto(booking: BookingRequest): Result<Unit> = runCatching {
        submitSupportTicket(
            author = UserProfile(uid = booking.takerId, fullName = booking.takerName, role = UserRole.TAKER),
            category = "Condition Photo Request",
            subject = "Recent Condition Photo Request: ${booking.itemTitle}",
            message = "Borrower requested an updated physical condition photograph for booking ${booking.id}."
        ).getOrThrow()
    }

    suspend fun uploadRecentItemPhoto(
        itemId: String,
        bookingId: String?,
        imageUrl: String
    ): Result<Unit> = runCatching {
        val cleanUrl = imageUrl.trim()
        functions.getHttpsCallable("updateRentalItem")
            .call(hashMapOf("itemId" to itemId, "recentConditionImageUrl" to cleanUrl))
            .await()
        Unit
    }

    // ==========================================
    // REVIEWS & RATINGS (BACKEND VALIDATED)
    // ==========================================

    suspend fun submitReview(
        itemId: String,
        author: UserProfile,
        rating: Int,
        comment: String
    ): Result<Unit> = runCatching {
        require(author.uid.isNotBlank()) { "Sign in to submit a review." }
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId,
            "rating" to rating.coerceIn(1, 5),
            "comment" to comment.trim()
        )
        try {
            functions.getHttpsCallable("submitReview").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Submit Review",
                    throwable = fnEx,
                    targetUid = author.uid,
                    functionName = "submitReview"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    // ==========================================
    // HELP & SUPPORT TICKETS
    // ==========================================

    suspend fun submitSupportTicket(
        author: UserProfile,
        category: String,
        subject: String,
        message: String,
        bookingId: String = ""
    ): Result<Unit> = runCatching {
        val payload = hashMapOf<String, Any>(
            "category" to category.trim().ifBlank { "General" },
            "subject" to subject.trim(),
            "message" to message.trim()
        )
        if (bookingId.isNotBlank()) payload["bookingId"] = bookingId.trim()
        try {
            functions.getHttpsCallable("createSupportTicket").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Submit Support Ticket",
                    throwable = fnEx,
                    functionName = "createSupportTicket"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    // ==========================================
    // FIREBASE STORAGE IMAGE UPLOAD & OPTIMIZATION
    // ==========================================

    data class KycUploadResult(
        val storagePath: String,
        val mimeType: String,
        val sizeBytes: Long
    )

    companion object {
        private const val MAX_KYC_UPLOAD_BYTES = 5 * 1024 * 1024 // 5 MB
        private val ALLOWED_KYC_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "application/pdf"
        )
    }

    /**
     * Private, least-privilege KYC document upload:
     * - Verifies authenticated UID and active Firebase Auth ID token before upload.
     * - Validates document type, MIME type (JPEG/PNG/WebP/PDF), and size (<= 5 MB).
     * - Uploads strictly to private UID-scoped path: kyc_documents/{uid}/{docSlug}_{uuid}_{ts}.{ext}.
     * - Reports live upload progress (0f..1f).
     * - Never creates or logs public tokenized download URLs.
     */
    suspend fun uploadKycDocument(
        uri: Uri,
        documentType: String,
        onProgress: (Float) -> Unit = {}
    ): Result<KycUploadResult> = runCatching {
        withContext(Dispatchers.IO) {
            val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
                ?: throw IllegalStateException("Application context unavailable for KYC upload.")

            val firebaseUser = FirebaseAuth.getInstance().currentUser
                ?: throw IllegalStateException("Please sign in again before uploading your KYC document.")
            val currentUid = firebaseUser.uid
            if (currentUid.isBlank()) {
                throw IllegalStateException("Authenticated user UID is missing.")
            }

            // Ensure Firebase Auth ID token is fresh before initiating Storage upload
            runCatching { firebaseUser.getIdToken(false).await() }
                .onFailure { throw IllegalStateException("Authentication session expired. Please sign in again.") }

            val normalizedDocType = documentType.trim().lowercase(Locale.US)
            val docSlug = when {
                normalizedDocType.contains("aadhaar") -> "aadhaar"
                normalizedDocType.contains("pan") -> "pan"
                normalizedDocType.contains("passport") -> "passport"
                normalizedDocType.contains("driving") || normalizedDocType == "dl" -> "driving_licence"
                else -> throw IllegalArgumentException("Unsupported document type: $documentType")
            }

            val resolver = appContext.contentResolver
            val detectedMime = (resolver.getType(uri) ?: "image/jpeg").trim().lowercase(Locale.US)
            if (detectedMime !in ALLOWED_KYC_MIME_TYPES) {
                throw IllegalArgumentException(
                    "Unsupported file type ($detectedMime). Please upload a JPEG, PNG, WebP image or PDF document."
                )
            }

            val (uploadBytes, finalMime, extension) = if (detectedMime == "application/pdf") {
                val rawPdf = resolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to read selected PDF document from device.")
                if (rawPdf.isEmpty()) {
                    throw IllegalArgumentException("Selected PDF file is empty.")
                }
                if (rawPdf.size > MAX_KYC_UPLOAD_BYTES) {
                    throw IllegalArgumentException("PDF exceeds the 5 MB maximum upload limit.")
                }
                Triple(rawPdf, "application/pdf", "pdf")
            } else {
                val compressed = runCatching { compressImage(appContext, uri) }.getOrNull()
                if (compressed != null && compressed.isNotEmpty() && compressed.size <= MAX_KYC_UPLOAD_BYTES) {
                    Triple(compressed, "image/jpeg", "jpg")
                } else {
                    val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Unable to read selected image from device.")
                    if (rawBytes.isEmpty()) {
                        throw IllegalArgumentException("Selected image file is empty.")
                    }
                    if (rawBytes.size > MAX_KYC_UPLOAD_BYTES) {
                        throw IllegalArgumentException("Image exceeds the 5 MB maximum upload limit.")
                    }
                    val ext = when (detectedMime) {
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> "jpg"
                    }
                    Triple(rawBytes, detectedMime, ext)
                }
            }

            val storagePath = "kyc_documents/$currentUid/${docSlug}_${UUID.randomUUID()}_${System.currentTimeMillis()}.$extension"
            val metadata = StorageMetadata.Builder()
                .setContentType(finalMime)
                .setCustomMetadata("uploadedAt", System.currentTimeMillis().toString())
                .setCustomMetadata("ownerUid", currentUid)
                .setCustomMetadata("documentType", docSlug)
                .build()

            val ref = storage.reference.child(storagePath)
            onProgress(0.05f)
            val uploadTask = ref.putBytes(uploadBytes, metadata)
            uploadTask.addOnProgressListener { snap ->
                val total = snap.totalByteCount
                if (total > 0L) {
                    val pct = (snap.bytesTransferred.toFloat() / total.toFloat()).coerceIn(0.05f, 0.98f)
                    onProgress(pct)
                }
            }
            uploadTask.await()
            onProgress(1f)

            Log.d("RentalRepository", "Private KYC document uploaded to $storagePath (${uploadBytes.size} bytes)")
            KycUploadResult(
                storagePath = storagePath,
                mimeType = finalMime,
                sizeBytes = uploadBytes.size.toLong()
            )
        }
    }

    /**
     * Authenticated read of a private KYC object directly via Firebase Storage SDK
     * (enforces storage.rules; never uses unauthenticated public download URLs).
     */
    suspend fun loadPrivateKycDocumentBytes(storagePath: String): Result<ByteArray> = runCatching {
        withContext(Dispatchers.IO) {
            val cleanPath = storagePath.trim().trimStart('/')
            require(cleanPath.startsWith("kyc_documents/") || cleanPath.startsWith("kyc/")) {
                "Invalid private KYC storage path."
            }
            storage.reference.child(cleanPath).getBytes(MAX_KYC_UPLOAD_BYTES.toLong()).await()
        }
    }

    suspend fun uploadImage(uri: Uri, folder: String = "general"): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()

            val cleanFolder = folder.trim('/').ifBlank { "general" }
            val isSensitiveFolder = cleanFolder.startsWith("kyc") ||
                cleanFolder == "dispute_evidence" ||
                cleanFolder == "damage_claims" ||
                cleanFolder == "handover" ||
                cleanFolder == "handover_proofs" ||
                cleanFolder == "return_proofs" ||
                cleanFolder == "booking_condition" ||
                cleanFolder == "support_attachments"

            // 1. Encode public catalog/avatar media as WebP (35-45% smaller than JPEG at high clarity);
            //    keep JPEG for sensitive KYC/evidence documents.
            val useWebP = !isSensitiveFolder
            val maxDim = if (cleanFolder == "avatars") 512 else 1400
            val imageBytes: ByteArray = if (appContext != null) {
                runCatching { compressImage(appContext, uri, maxDimension = maxDim, useWebP = useWebP) }.getOrNull()
                    ?: appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Could not read image from device")
            } else {
                throw IllegalStateException("Application context unavailable for image upload")
            }
            if (imageBytes.isEmpty()) {
                throw IllegalArgumentException("Selected file is empty.")
            }
            if (imageBytes.size > MAX_KYC_UPLOAD_BYTES) {
                throw IllegalArgumentException("File exceeds the 5 MB upload limit.")
            }

            val firebaseUser = FirebaseAuth.getInstance().currentUser
                ?: throw IllegalStateException("Authentication required to upload media.")
            val currentUid = firebaseUser.uid
            val ext = if (useWebP) "webp" else "jpg"
            val mimeType = if (useWebP) "image/webp" else "image/jpeg"
            val baseStem = "${UUID.randomUUID()}_${System.currentTimeMillis()}"
            val fileName = "$cleanFolder/$currentUid/$baseStem.$ext"
            val metadata = StorageMetadata.Builder()
                .setContentType(mimeType)
                .setCacheControl(if (isSensitiveFolder) "private, no-store" else "public, max-age=604800")
                .setCustomMetadata("uploadedAt", System.currentTimeMillis().toString())
                .setCustomMetadata("ownerUid", currentUid)
                .build()

            // 2. Upload directly to canonical bucket gs://rentsphere-9a9a2.firebasestorage.app
            val primaryAttempt = runCatching {
                val ref = storage.reference.child(fileName)
                ref.putBytes(imageBytes, metadata).await()
                if (cleanFolder.startsWith("kyc")) {
                    // Private KYC paths must never expose public download URLs
                    Log.d("RentalRepository", "Private KYC file stored at $fileName (${imageBytes.size} bytes)")
                    fileName
                } else {
                    val downloadUrl = ref.downloadUrl.await().toString()
                    // For product listing photos, also generate & upload a compact 360px WebP thumbnail
                    // so marketplace grids never download full-resolution original images.
                    if (cleanFolder == "items" || cleanFolder == "recent_photos") {
                        runCatching {
                            val thumbBytes = compressImage(appContext, uri, maxDimension = 360, quality = 76, useWebP = true)
                            if (thumbBytes.isNotEmpty() && thumbBytes.size < imageBytes.size) {
                                val thumbPath = "$cleanFolder/$currentUid/thumb_$baseStem.webp"
                                val thumbMeta = StorageMetadata.Builder()
                                    .setContentType("image/webp")
                                    .setCacheControl("public, max-age=2592000")
                                    .setCustomMetadata("variant", "thumbnail_360")
                                    .setCustomMetadata("ownerUid", currentUid)
                                    .build()
                                val thumbRef = storage.reference.child(thumbPath)
                                thumbRef.putBytes(thumbBytes, thumbMeta).await()
                                val thumbUrl = thumbRef.downloadUrl.await().toString()
                                if (thumbUrl.isNotBlank()) {
                                    uploadedThumbnailByOriginalUrl[downloadUrl] = thumbUrl
                                }
                            }
                        }
                    }
                    if (!isSensitiveFolder) {
                        Log.d("RentalRepository", "Uploaded media to $fileName (${imageBytes.size} bytes)")
                    }
                    downloadUrl
                }
            }
            if (primaryAttempt.isSuccess && primaryAttempt.getOrThrow().isNotBlank()) {
                return@withContext primaryAttempt.getOrThrow()
            }

            Log.w("RentalRepository", "Storage upload failed for $cleanFolder: ${primaryAttempt.exceptionOrNull()?.message}")

            // Never fall back to storing private KYC or evidence documents as Base64 inside Firestore.
            if (isSensitiveFolder) {
                throw primaryAttempt.exceptionOrNull()
                    ?: IllegalStateException("Secure cloud upload failed for $cleanFolder. Please check connection and retry.")
            }

            // Resilient fallback only for non-sensitive general item/avatar previews
            val base64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            Log.d("RentalRepository", "Using safe Base64 data URI fallback for image (${imageBytes.size} bytes)")
            "data:$mimeType;base64,$base64"
        }
    }

    private fun compressImage(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1400,
        quality: Int = 82,
        useWebP: Boolean = false
    ): ByteArray {
        val resolver = context.contentResolver

        // Inspect bounds only first
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, boundsOptions)
        }

        var sampleSize = 1
        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth > maxDimension || rawHeight > maxDimension) {
            val halfW = rawWidth / 2
            val halfH = rawHeight / 2
            while ((halfW / sampleSize) >= maxDimension && (halfH / sampleSize) >= maxDimension) {
                sampleSize *= 2
            }
        }

        // Decode sampled bitmap
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, decodeOptions)
        } ?: throw IllegalStateException("Unable to decode bitmap from $uri")

        var scaled: Bitmap = decoded
        var finalBitmap: Bitmap = decoded
        try {
            // Read EXIF rotation if available
            val rotationDegrees = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }
            }.getOrNull() ?: 0f

            // Apply scale down if needed
            scaled = if (decoded.width > maxDimension || decoded.height > maxDimension) {
                val ratio = minOf(maxDimension.toFloat() / decoded.width, maxDimension.toFloat() / decoded.height)
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            // Apply rotation if needed
            finalBitmap = if (rotationDegrees != 0f) {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
            } else {
                scaled
            }

            val out = ByteArrayOutputStream()
            val format = if (useWebP) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            } else {
                Bitmap.CompressFormat.JPEG
            }
            finalBitmap.compress(format, quality, out)
            return out.toByteArray()
        } finally {
            if (finalBitmap !== scaled && !finalBitmap.isRecycled) finalBitmap.recycle()
            if (scaled !== decoded && !scaled.isRecycled) scaled.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    suspend fun submitUserKyc(
        uid: String,
        userEmail: String,
        userName: String,
        documentType: String,
        documentNumber: String,
        documentImageUrl: String,
        mimeType: String = "image/jpeg",
        fileSizeBytes: Long = 0L
    ): Result<Unit> = runCatching {
        val cleanType = documentType.trim()
        val cleanNumber = documentNumber.trim()
        val cleanRef = documentImageUrl.trim()
        require(uid.isNotBlank()) { "Authentication required for KYC submission." }
        require(cleanType.isNotBlank()) { "KYC document type is required." }
        require(cleanNumber.isNotBlank()) { "KYC document number is required." }

        val isPrivatePath = cleanRef.startsWith("kyc_documents/$uid/") || cleanRef.startsWith("kyc/$uid/")
        val isLegacyHttps = cleanRef.startsWith("https://") || cleanRef.startsWith("http://127.0.0.1:") || cleanRef.startsWith("http://10.0.2.2:")
        require(isPrivatePath || isLegacyHttps) {
            "Please upload a clear ID photo or PDF to your private Cloud Storage folder before submitting KYC."
        }

        val payload = hashMapOf<String, Any>(
            "documentType" to cleanType,
            "documentNumber" to cleanNumber,
            "mimeType" to mimeType,
            "fileSizeBytes" to fileSizeBytes
        )
        if (isPrivatePath) {
            payload["storagePath"] = cleanRef
        } else {
            payload["documentImageUrl"] = cleanRef
        }
        try {
            val result = functions.getHttpsCallable("submitKyc").call(payload).await()
            val responseMap = result.data as? Map<*, *>
            val success = responseMap?.get("success") as? Boolean ?: false
            if (!success) {
                throw IllegalStateException("KYC submission failed validation on server.")
            }
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Submit KYC",
                    throwable = fnEx,
                    targetUid = uid,
                    functionName = "submitKyc"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun approveUserKyc(user: UserProfile, actor: UserProfile? = null): Result<Unit> = runCatching {
        require(user.uid.isNotBlank()) { "Target user UID is missing." }
        val payload = hashMapOf<String, Any>(
            "targetUid" to user.uid,
            "decision" to "APPROVE"
        )
        try {
            functions.getHttpsCallable("reviewKyc").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Approve KYC",
                    throwable = fnEx,
                    targetUid = user.uid,
                    functionName = "reviewKyc"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun rejectUserKyc(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> = runCatching {
        require(user.uid.isNotBlank()) { "Target user UID is missing." }
        val cleanReason = reason.trim().ifBlank { "Document unreadable or credentials mismatch." }
        val payload = hashMapOf<String, Any>(
            "targetUid" to user.uid,
            "decision" to "REJECT",
            "reason" to cleanReason
        )
        try {
            functions.getHttpsCallable("reviewKyc").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Reject KYC",
                    throwable = fnEx,
                    targetUid = user.uid,
                    functionName = "reviewKyc"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun requestUserReKyc(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> = runCatching {
        require(user.uid.isNotBlank()) { "Target user UID is missing." }
        val cleanReason = reason.trim().ifBlank { "Periodic compliance re-verification requested by administrator." }
        val payload = hashMapOf<String, Any>(
            "targetUid" to user.uid,
            "decision" to "RE_KYC_REQUIRED",
            "reason" to cleanReason
        )
        try {
            functions.getHttpsCallable("reviewKyc").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Request Re-KYC",
                    throwable = fnEx,
                    targetUid = user.uid,
                    functionName = "reviewKyc"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun resolveDispute(bookingId: String, refundDepositToTaker: Boolean, actor: UserProfile? = null): Result<Unit> =
        runCatching {
            val openDisputesSnap = db.collection("disputes")
                .whereEqualTo("bookingId", bookingId)
                .get()
                .await()
            val openDoc = openDisputesSnap.documents.firstOrNull {
                val st = it.getString("status").orEmpty()
                st != "RESOLVED"
            }
            if (openDoc != null) {
                val decision = if (refundDepositToTaker) "FULL_REFUND_TO_BORROWER" else "FULL_CLAIM_TO_OWNER"
                val summary = if (refundDepositToTaker) {
                    "Admin arbitrated full deposit refund to borrower."
                } else {
                    "Admin approved owner claim deduction on security deposit."
                }
                resolveDisputeBackend(
                    disputeId = openDoc.id,
                    decision = decision,
                    approvedDeductionPaise = 0L,
                    resolutionSummary = summary
                ).getOrThrow()
                settleSecurityDepositBackend(bookingId = bookingId).getOrThrow()
            } else {
                processDepositRefundBackend(bookingId).getOrThrow()
            }
            Unit
        }

    suspend fun dispatchNotification(
        recipientEmail: String,
        subject: String,
        body: String,
        eventType: String
    ) = runCatching {
        if (recipientEmail.isBlank()) return@runCatching
        // System Firestore notifications are created exclusively by trusted Cloud Functions.
        // Display local Android notification feedback when context is available.
        val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
        if (appContext != null) {
            DeviceNotificationHelper.showDeviceNotification(
                context = appContext,
                title = subject,
                body = body,
                eventType = eventType
            )
        }
    }.onFailure {
        Log.w("RentalRepository", "Local device notification notice: ${it.message}")
    }

    private suspend fun dispatchEmail(
        recipientEmail: String,
        subject: String,
        body: String,
        eventType: String
    ) = dispatchNotification(recipientEmail, subject, body, eventType)

    /** Mark a single notification as read via authenticated recipient-verified Cloud Function */
    suspend fun markNotificationAsRead(notificationId: String): Result<Unit> = runCatching {
        val cleanId = notificationId.trim()
        if (cleanId.isBlank()) return@runCatching
        functions.getHttpsCallable("markNotificationsRead")
            .call(hashMapOf("notificationId" to cleanId))
            .await()
        Unit
    }

    /** Mark all unread notifications for the authenticated account as read */
    suspend fun markAllNotificationsAsRead(): Result<Unit> = runCatching {
        functions.getHttpsCallable("markNotificationsRead")
            .call(hashMapOf("markAll" to true))
            .await()
        Unit
    }

    /** Delete a specific in-app notification via authenticated Cloud Function (recipient-verified) */
    suspend fun deleteNotification(notificationId: String): Result<Unit> = runCatching {
        val cleanId = notificationId.trim()
        if (cleanId.isNotBlank()) {
            functions.getHttpsCallable("dismissNotifications")
                .call(hashMapOf("notificationId" to cleanId))
                .await()
        }
    }

    /** Clear all in-app notifications for the authenticated user via Cloud Function */
    suspend fun clearAllNotifications(userEmail: String = ""): Result<Unit> = runCatching {
        functions.getHttpsCallable("dismissNotifications")
            .call(hashMapOf("clearAll" to true))
            .await()
    }

    // ==========================================
    // RENTAL ENGINE BACKEND CLOUD FUNCTIONS INTEGRATION (CANONICAL CONTRACT)
    // ==========================================

    suspend fun calculateBookingPrice(
        itemId: String,
        durationMode: String,
        numberOfPeriods: Int = 1,
        requestedStartAt: Long = 0L,
        requestedEndAt: Long = 0L,
        deliveryFeePaise: Long = 0L,
        quantity: Int = 1
    ): Result<BookingPricingSnapshot> = runCatching {
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId,
            "durationMode" to durationMode,
            "numberOfPeriods" to numberOfPeriods,
            "deliveryFeePaise" to deliveryFeePaise,
            "quantity" to quantity
        )
        if (requestedStartAt > 0L) payload["requestedStartAt"] = requestedStartAt
        if (requestedEndAt > 0L) payload["requestedEndAt"] = requestedEndAt

        val result = functions.getHttpsCallable("calculateBookingPrice").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        val data = result.data as? Map<String, Any> ?: emptyMap()
        val parsedMode = data["durationMode"] as? String ?: durationMode
        val parsedTaxes = (data["taxesPaise"] as? Number)?.toLong() ?: 0L
        val parsedDiscounts = (data["discountsPaise"] as? Number)?.toLong() ?: 0L
        val parsedGrandTotal = (data["grandTotalPaise"] as? Number)?.toLong() ?: 0L

        BookingPricingSnapshot(
            durationMode = parsedMode,
            agreedDurationMs = (data["agreedDurationMs"] as? Number)?.toLong() ?: 0L,
            numberOfPeriods = (data["numberOfPeriods"] as? Number)?.toInt() ?: numberOfPeriods,
            rentalChargePaise = (data["rentalChargePaise"] as? Number)?.toLong() ?: 0L,
            securityDepositPaise = (data["securityDepositPaise"] as? Number)?.toLong() ?: 0L,
            deliveryFeePaise = (data["deliveryFeePaise"] as? Number)?.toLong() ?: 0L,
            taxesPaise = parsedTaxes,
            discountsPaise = parsedDiscounts,
            grandTotalPaise = parsedGrandTotal,
            platformCommissionPaise = (data["platformCommissionPaise"] as? Number)?.toLong() ?: 0L,
            currency = data["currency"] as? String ?: "INR",
            calculatedAt = (data["calculatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            rentalDurationMode = parsedMode,
            taxPaise = parsedTaxes,
            discountPaise = parsedDiscounts,
            totalAmountPaise = parsedGrandTotal
        )
    }

    suspend fun evaluateItemServiceability(
        itemId: String,
        customerPin: String = "",
        customerLat: Double? = null,
        customerLon: Double? = null,
        customerDistrict: String = "",
        customerState: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId,
            "customerPin" to customerPin,
            "customerDistrict" to customerDistrict,
            "customerState" to customerState
        )
        if (customerLat != null) payload["customerLat"] = customerLat
        if (customerLon != null) payload["customerLon"] = customerLon
        val result = functions.getHttpsCallable("evaluateItemServiceability").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun createRentalBookingBackend(
        itemId: String,
        durationMode: String,
        numberOfPeriods: Int = 1,
        requestedStartAt: Long = 0L,
        requestedEndAt: Long = 0L,
        selectedScope: String = "HYPER_LOCAL",
        deliveryMethod: String = "VENDOR_DELIVERY",
        returnMethod: String = "vendor_pickup",
        destinationPinCode: String = "",
        customerLat: Double? = null,
        customerLon: Double? = null,
        customerDistrict: String = "",
        customerState: String = "",
        quantity: Int = 1,
        deliveryPartner: String? = null,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<String> = runCatching {
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId,
            "durationMode" to durationMode,
            "numberOfPeriods" to numberOfPeriods,
            "selectedScope" to selectedScope,
            "deliveryMethod" to deliveryMethod,
            "returnMethod" to returnMethod,
            "destinationPinCode" to destinationPinCode,
            "customerDistrict" to customerDistrict,
            "customerState" to customerState,
            "quantity" to quantity,
            "idempotencyKey" to idempotencyKey
        )
        if (requestedStartAt > 0L) payload["requestedStartAt"] = requestedStartAt
        if (requestedEndAt > 0L) payload["requestedEndAt"] = requestedEndAt
        if (customerLat != null) payload["customerLat"] = customerLat
        if (customerLon != null) payload["customerLon"] = customerLon
        if (!deliveryPartner.isNullOrBlank()) payload["deliveryPartner"] = deliveryPartner

        val result = functions.getHttpsCallable("createRentalBooking").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        val data = result.data as? Map<String, Any> ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val nestedBooking = data["booking"] as? Map<String, Any>
        (data["bookingId"] as? String)
            ?: (nestedBooking?.get("id") as? String)
            ?: throw IllegalStateException("Booking ID not returned from backend")
    }

    suspend fun generateHandoverChallenge(bookingId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId)
        val result = functions.getHttpsCallable("generateHandoverChallenge").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun scanHandoverQR(bookingId: String, qrToken: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId, "qrToken" to qrToken)
        val result = functions.getHttpsCallable("scanHandoverQR").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun verifyHandoverOtpBackend(bookingId: String, enteredOtp: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId, "enteredOtp" to enteredOtp.trim())
        val result = functions.getHttpsCallable("verifyHandoverOTP").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun confirmHandoverBackend(
        bookingId: String,
        qrToken: String,
        enteredOtp: String,
        condition: String,
        accessories: List<String>,
        evidenceImages: List<String>,
        serialNumber: String = "",
        notes: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId,
            "qrToken" to qrToken.trim(),
            "enteredOtp" to enteredOtp.trim(),
            "condition" to condition.trim(),
            "accessories" to accessories,
            "evidenceImages" to evidenceImages,
            "serialNumber" to serialNumber.trim(),
            "notes" to notes.trim()
        )
        val result = try {
            functions.getHttpsCallable("confirmHandover").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Confirm Physical Handover",
                    throwable = fnEx,
                    functionName = "confirmHandover"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun requestReturnBackend(
        bookingId: String,
        returnMethod: String,
        requestedDate: String = "",
        requestedTimeSlot: String = "",
        pickupLocation: String = "",
        customerNotes: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "returnMethod" to returnMethod,
            "requestedDate" to requestedDate,
            "requestedTimeSlot" to requestedTimeSlot,
            "pickupLocation" to pickupLocation,
            "customerNotes" to customerNotes
        )
        val result = functions.getHttpsCallable("requestReturn").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun approveReturnRequestBackend(returnRequestId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("returnRequestId" to returnRequestId)
        val result = functions.getHttpsCallable("approveReturnRequest").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun scheduleReturnBackend(returnRequestId: String, scheduledTimestamp: Long): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("returnRequestId" to returnRequestId, "scheduledTimestamp" to scheduledTimestamp)
        val result = functions.getHttpsCallable("scheduleReturn").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun assignReturnPickupBackend(
        returnRequestId: String,
        staffId: String,
        staffName: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "returnRequestId" to returnRequestId,
            "staffId" to staffId,
            "staffName" to staffName
        )
        val result = functions.getHttpsCallable("assignReturnPickup").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun generateReturnChallenge(returnRequestId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("returnRequestId" to returnRequestId)
        val result = functions.getHttpsCallable("generateReturnChallenge").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun scanReturnQR(returnRequestId: String, qrToken: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("returnRequestId" to returnRequestId, "qrToken" to qrToken)
        val result = functions.getHttpsCallable("scanReturnQR").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun verifyReturnOtpBackend(returnRequestId: String, enteredOtp: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("returnRequestId" to returnRequestId, "enteredOtp" to enteredOtp.trim())
        val result = functions.getHttpsCallable("verifyReturnOTP").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun confirmReturnReceiptBackend(
        returnRequestId: String,
        qrToken: String,
        enteredOtp: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "returnRequestId" to returnRequestId,
            "qrToken" to qrToken,
            "enteredOtp" to enteredOtp.trim()
        )
        val result = functions.getHttpsCallable("confirmReturnReceipt").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun submitReturnInspectionBackend(
        returnRequestId: String,
        condition: String,
        missingAccessories: List<String>,
        evidenceImages: List<String>,
        vendorNotes: String,
        claimAmountPaise: Long
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "returnRequestId" to returnRequestId,
            "condition" to condition,
            "missingAccessories" to missingAccessories,
            "evidenceImages" to evidenceImages,
            "vendorNotes" to vendorNotes,
            "claimAmountPaise" to claimAmountPaise
        )
        val result = functions.getHttpsCallable("submitReturnInspection").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun processDepositRefundBackend(bookingId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId)
        val result = functions.getHttpsCallable("processDepositRefund").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    fun observeHandoverRecord(bookingId: String): Flow<HandoverRecord?> = callbackFlow {
        val registration = db.collection("handoverRecords")
            .whereEqualTo("bookingId", bookingId)
            .limit(1)
            .addSnapshotListener { snapshot, _ ->
                val record = snapshot?.documents?.firstOrNull()?.toObject(HandoverRecord::class.java)
                trySend(record)
            }
        awaitClose { registration.remove() }
    }

    fun observeReturnRequest(bookingId: String): Flow<ReturnRequest?> = callbackFlow {
        val registration = db.collection("returnRequests")
            .whereEqualTo("bookingId", bookingId)
            .limit(1)
            .addSnapshotListener { snapshot, _ ->
                val record = snapshot?.documents?.firstOrNull()?.toObject(ReturnRequest::class.java)
                trySend(record)
            }
        awaitClose { registration.remove() }
    }

    fun observeReturnInspection(bookingId: String): Flow<ReturnInspection?> = callbackFlow {
        val registration = db.collection("returnInspections")
            .whereEqualTo("bookingId", bookingId)
            .limit(1)
            .addSnapshotListener { snapshot, _ ->
                val record = snapshot?.documents?.firstOrNull()?.toObject(ReturnInspection::class.java)
                trySend(record)
            }
        awaitClose { registration.remove() }
    }

    // ==========================================
    // PHASE 8: PAYMENT GATEWAY, REFUNDS & OWNER SETTLEMENTS
    // ==========================================

    suspend fun createPaymentOrderBackend(
        bookingId: String,
        paymentMethod: String = "ONLINE_ESCROW",
        paymentChannel: String = "UPI"
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf(
            "bookingId" to bookingId,
            "paymentMethod" to paymentMethod,
            "paymentChannel" to paymentChannel
        )
        val result = functions.getHttpsCallable("createPaymentOrder").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun verifyPaymentBackend(
        paymentId: String,
        gatewayOrderId: String,
        gatewayPaymentId: String,
        gatewaySignature: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf(
            "paymentId" to paymentId,
            "gatewayOrderId" to gatewayOrderId,
            "gatewayPaymentId" to gatewayPaymentId,
            "gatewaySignature" to gatewaySignature
        )
        val result = functions.getHttpsCallable("verifyPayment").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun initiateRefundBackend(
        bookingId: String,
        paymentId: String = "",
        amountPaise: Long? = null,
        reason: String = "Security deposit / rental refund",
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId,
            "reason" to reason,
            "idempotencyKey" to idempotencyKey
        )
        if (paymentId.isNotBlank()) payload["paymentId"] = paymentId
        if (amountPaise != null) payload["amountPaise"] = amountPaise
        val result = functions.getHttpsCallable("initiateRefund").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun reconcilePaymentBackend(paymentId: String): Result<Map<String, Any>> = runCatching {
        val result = functions.getHttpsCallable("reconcilePayment")
            .call(hashMapOf("paymentId" to paymentId))
            .await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun reconcileRefundBackend(refundId: String): Result<Map<String, Any>> = runCatching {
        val result = functions.getHttpsCallable("reconcileRefund")
            .call(hashMapOf("refundId" to refundId))
            .await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun calculateOwnerEarningsBackend(ownerUid: String = ""): Result<OwnerEarningsSummary> = runCatching {
        val payload = if (ownerUid.isNotBlank()) hashMapOf("ownerUid" to ownerUid) else hashMapOf()
        val result = functions.getHttpsCallable("calculateOwnerEarnings").call(payload).await()
        val m = result.data as? Map<*, *> ?: emptyMap<String, Any>()
        OwnerEarningsSummary(
            ownerId = (m["ownerId"] as? String).orEmpty(),
            grossRentalPaise = (m["grossRentalPaise"] as? Number)?.toLong() ?: 0L,
            platformFeesPaise = (m["platformFeesPaise"] as? Number)?.toLong() ?: 0L,
            taxesPaise = (m["taxesPaise"] as? Number)?.toLong() ?: 0L,
            recognizedPayablePaise = (m["recognizedPayablePaise"] as? Number)?.toLong() ?: 0L,
            pendingSettlementPaise = (m["pendingSettlementPaise"] as? Number)?.toLong() ?: 0L,
            completedPayoutsPaise = (m["completedPayoutsPaise"] as? Number)?.toLong() ?: 0L,
            eligibleSettlementPaise = (m["eligibleSettlementPaise"] as? Number)?.toLong() ?: 0L
        )
    }

    suspend fun initiateOwnerSettlementBackend(
        ownerUid: String = "",
        amountPaise: Long? = null,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>("idempotencyKey" to idempotencyKey)
        if (ownerUid.isNotBlank()) payload["ownerUid"] = ownerUid
        if (amountPaise != null) payload["amountPaise"] = amountPaise
        val result = functions.getHttpsCallable("initiateOwnerSettlement").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    fun observePaymentsForUser(uid: String): Flow<List<PaymentRecord>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("payments")
            .whereEqualTo("takerId", uid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(PaymentRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeRefundsForUser(uid: String): Flow<List<RefundRecord>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("refunds")
            .whereEqualTo("takerId", uid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(RefundRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeSettlementsForOwner(ownerUid: String): Flow<List<OwnerSettlementRecord>> = callbackFlow {
        if (ownerUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("ownerSettlements")
            .whereEqualTo("ownerId", ownerUid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(OwnerSettlementRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    // ==========================================
    // PHASE 9: CART, MULTI-OWNER CHECKOUT, PRICING & BOOKING TIMELINE
    // ==========================================

    fun observeCartItems(uid: String): Flow<List<CartItem>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("cartItems")
            .whereEqualTo("uid", uid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(CartItem::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.updatedAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun addToCart(
        user: UserProfile,
        item: RentalItem,
        quantity: Int,
        durationMode: String,
        numberOfPeriods: Int,
        requestedStartAt: Long,
        requestedEndAt: Long,
        deliveryMethod: String,
        returnMethod: String,
        scope: GeoScope,
        deliveryPartner: DeliveryPartner?,
        destinationPinCode: String,
        deliveryAddress: String,
        instructions: String = "",
        incrementIfDuplicate: Boolean = false
    ): Result<Unit> = runCatching {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty().ifBlank { user.uid }
        require(currentUid.isNotBlank()) { "Sign in to add items to your cart." }
        require(item.id.isNotBlank()) { "Invalid item reference." }
        require(quantity in 1..50) { "Quantity must be between 1 and 50." }

        val payload = hashMapOf<String, Any>(
            "itemId" to item.id.trim(),
            "quantity" to quantity,
            "durationMode" to durationMode,
            "numberOfPeriods" to numberOfPeriods.coerceAtLeast(1),
            "requestedStartAt" to requestedStartAt,
            "requestedEndAt" to requestedEndAt,
            "deliveryMethod" to deliveryMethod,
            "returnMethod" to returnMethod,
            "selectedScope" to scope.name,
            "destinationPinCode" to destinationPinCode.trim(),
            "deliveryAddress" to deliveryAddress.trim(),
            "instructions" to instructions.trim(),
            "incrementIfDuplicate" to incrementIfDuplicate
        )
        if (!deliveryPartner?.name.isNullOrBlank()) {
            payload["deliveryPartner"] = deliveryPartner!!.name
        }

        try {
            functions.getHttpsCallable("upsertCartItem").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Add to Cart",
                    throwable = fnEx,
                    targetUid = currentUid,
                    functionName = "upsertCartItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun updateCartItem(
        cartItem: CartItem,
        quantity: Int = cartItem.quantity,
        numberOfPeriods: Int = cartItem.numberOfPeriods,
        requestedStartAt: Long = cartItem.requestedStartAt,
        requestedEndAt: Long = cartItem.requestedEndAt,
        deliveryMethod: String = cartItem.deliveryMethod,
        returnMethod: String = cartItem.returnMethod,
        selectedScope: String = cartItem.selectedScope,
        destinationPinCode: String = cartItem.destinationPinCode,
        deliveryAddress: String = cartItem.deliveryAddress,
        instructions: String = cartItem.instructions
    ): Result<Unit> = runCatching {
        require(quantity in 1..50) { "Quantity must be between 1 and 50." }
        val payload = hashMapOf<String, Any>(
            "cartItemId" to cartItem.id,
            "quantity" to quantity,
            "numberOfPeriods" to numberOfPeriods.coerceAtLeast(1),
            "requestedStartAt" to requestedStartAt,
            "requestedEndAt" to requestedEndAt,
            "deliveryMethod" to deliveryMethod,
            "returnMethod" to returnMethod,
            "selectedScope" to selectedScope,
            "destinationPinCode" to destinationPinCode.trim(),
            "deliveryAddress" to deliveryAddress.trim(),
            "instructions" to instructions.trim()
        )
        try {
            functions.getHttpsCallable("updateCartItem").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Cart Item",
                    throwable = fnEx,
                    functionName = "updateCartItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun removeFromCart(cartItemId: String): Result<Unit> = runCatching {
        val cleanId = cartItemId.trim()
        require(cleanId.isNotBlank()) { "Cart item ID is required." }
        try {
            functions.getHttpsCallable("removeCartItem")
                .call(hashMapOf("cartItemId" to cleanId))
                .await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Remove Cart Item",
                    throwable = fnEx,
                    functionName = "removeCartItem"
                ).userFriendlyMessage
            )
        }
        Unit
    }

    suspend fun calculateBookingPriceBackend(
        itemId: String,
        durationMode: String,
        requestedStartAt: Long,
        requestedEndAt: Long,
        numberOfPeriods: Int,
        deliveryFeePaise: Long,
        quantity: Int = 1
    ): Result<ServerPricingBreakdown> = runCatching {
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId,
            "durationMode" to durationMode.trim().lowercase(),
            "requestedStartAt" to requestedStartAt,
            "requestedEndAt" to requestedEndAt,
            "numberOfPeriods" to numberOfPeriods.coerceAtLeast(1),
            "deliveryFeePaise" to deliveryFeePaise.coerceAtLeast(0L),
            "quantity" to quantity.coerceIn(1, 50)
        )
        val res = functions.getHttpsCallable("calculateBookingPrice").call(payload).await()
        val m = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        ServerPricingBreakdown(
            durationMode = (m["durationMode"] as? String).orEmpty(),
            agreedDurationMs = (m["agreedDurationMs"] as? Number)?.toLong() ?: 0L,
            numberOfPeriods = (m["numberOfPeriods"] as? Number)?.toInt() ?: numberOfPeriods,
            rentalChargePaise = (m["rentalChargePaise"] as? Number)?.toLong() ?: 0L,
            securityDepositPaise = (m["securityDepositPaise"] as? Number)?.toLong() ?: 0L,
            deliveryFeePaise = (m["deliveryFeePaise"] as? Number)?.toLong() ?: 0L,
            taxesPaise = (m["taxesPaise"] as? Number)?.toLong() ?: 0L,
            platformCommissionPaise = (m["platformCommissionPaise"] as? Number)?.toLong() ?: 0L,
            discountsPaise = (m["discountsPaise"] as? Number)?.toLong() ?: 0L,
            grandTotalPaise = (m["grandTotalPaise"] as? Number)?.toLong() ?: 0L,
            currency = (m["currency"] as? String) ?: "INR"
        )
    }

    private fun parsePricingBreakdown(m: Map<*, *>?): ServerPricingBreakdown? {
        m ?: return null
        return ServerPricingBreakdown(
            durationMode = (m["durationMode"] as? String).orEmpty(),
            agreedDurationMs = (m["agreedDurationMs"] as? Number)?.toLong() ?: 0L,
            numberOfPeriods = (m["numberOfPeriods"] as? Number)?.toInt() ?: 1,
            rentalChargePaise = (m["rentalChargePaise"] as? Number)?.toLong() ?: 0L,
            securityDepositPaise = (m["securityDepositPaise"] as? Number)?.toLong() ?: 0L,
            deliveryFeePaise = (m["deliveryFeePaise"] as? Number)?.toLong() ?: 0L,
            taxesPaise = (m["taxesPaise"] as? Number)?.toLong() ?: 0L,
            platformCommissionPaise = (m["platformCommissionPaise"] as? Number)?.toLong() ?: 0L,
            discountsPaise = (m["discountsPaise"] as? Number)?.toLong() ?: 0L,
            grandTotalPaise = (m["grandTotalPaise"] as? Number)?.toLong() ?: 0L,
            currency = (m["currency"] as? String) ?: "INR"
        )
    }

    suspend fun validateCartBackend(destinationPinCode: String = ""): Result<ValidatedCartSummary> = runCatching {
        val payload = hashMapOf<String, Any>()
        if (destinationPinCode.isNotBlank()) payload["destinationPinCode"] = destinationPinCode.trim()
        val res = functions.getHttpsCallable("validateCart").call(payload).await()
        val m = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        val rawLines = (m["lines"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val parsedLines = rawLines.map { lm ->
            ValidatedCartLine(
                cartItemId = (lm["cartItemId"] as? String).orEmpty(),
                itemId = (lm["itemId"] as? String).orEmpty(),
                itemTitle = (lm["itemTitle"] as? String).orEmpty(),
                ownerId = (lm["ownerId"] as? String).orEmpty(),
                ownerName = (lm["ownerName"] as? String).orEmpty(),
                quantity = (lm["quantity"] as? Number)?.toInt() ?: 1,
                durationMode = (lm["durationMode"] as? String).orEmpty(),
                numberOfPeriods = (lm["numberOfPeriods"] as? Number)?.toInt() ?: 1,
                requestedStartAt = (lm["requestedStartAt"] as? Number)?.toLong() ?: 0L,
                requestedEndAt = (lm["requestedEndAt"] as? Number)?.toLong() ?: 0L,
                deliveryMethod = (lm["deliveryMethod"] as? String).orEmpty(),
                returnMethod = (lm["returnMethod"] as? String).orEmpty(),
                selectedScope = (lm["selectedScope"] as? String).orEmpty(),
                destinationPinCode = (lm["destinationPinCode"] as? String).orEmpty(),
                isValid = lm["isValid"] as? Boolean ?: false,
                failureReason = lm["failureReason"] as? String,
                pricing = parsePricingBreakdown(lm["pricingSnapshot"] as? Map<*, *>)
            )
        }
        val rawGroups = (m["ownerGroups"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val parsedGroups = rawGroups.map { gm ->
            val groupOwnerId = (gm["ownerId"] as? String).orEmpty()
            ValidatedCartOwnerGroup(
                ownerId = groupOwnerId,
                ownerName = (gm["ownerName"] as? String).orEmpty(),
                lines = parsedLines.filter { it.ownerId == groupOwnerId },
                subtotalPayablePaise = (gm["subtotalPayablePaise"] as? Number)?.toLong() ?: 0L
            )
        }
        ValidatedCartSummary(
            allValid = m["allValid"] as? Boolean ?: false,
            empty = m["empty"] as? Boolean ?: parsedLines.isEmpty(),
            lines = parsedLines,
            ownerGroups = parsedGroups,
            totalRentalChargePaise = (m["totalRentalChargePaise"] as? Number)?.toLong() ?: 0L,
            totalDiscountsPaise = (m["totalDiscountsPaise"] as? Number)?.toLong() ?: 0L,
            totalDeliveryFeePaise = (m["totalDeliveryFeePaise"] as? Number)?.toLong() ?: 0L,
            totalTaxesPaise = (m["totalTaxesPaise"] as? Number)?.toLong() ?: 0L,
            totalDepositPaise = (m["totalDepositPaise"] as? Number)?.toLong() ?: 0L,
            totalPayablePaise = (m["totalPayablePaise"] as? Number)?.toLong() ?: 0L
        )
    }

    suspend fun createCheckoutBackend(
        paymentMethod: String,
        destinationPinCode: String,
        deliveryAddress: String,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<CheckoutOrderRecord> = runCatching {
        val payload = hashMapOf<String, Any>(
            "paymentMethod" to paymentMethod.trim().uppercase(),
            "destinationPinCode" to destinationPinCode.trim(),
            "deliveryAddress" to deliveryAddress.trim(),
            "requirePaymentBeforeApproval" to (paymentMethod.trim().uppercase() != "CASH_ON_DELIVERY"),
            "idempotencyKey" to idempotencyKey
        )
        val res = try {
            functions.getHttpsCallable("createCheckout").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Create Multi-Item Checkout",
                    throwable = fnEx,
                    functionName = "createCheckout"
                ).userFriendlyMessage
            )
        }
        val m = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        val cm = m["checkout"] as? Map<*, *> ?: emptyMap<String, Any>()
        @Suppress("UNCHECKED_CAST")
        CheckoutOrderRecord(
            id = (m["checkoutId"] as? String) ?: (cm["id"] as? String).orEmpty(),
            takerId = (cm["takerId"] as? String).orEmpty(),
            bookingIds = (cm["bookingIds"] as? List<String>) ?: emptyList(),
            ownerIds = (cm["ownerIds"] as? List<String>) ?: emptyList(),
            itemCount = (cm["itemCount"] as? Number)?.toInt() ?: 0,
            paymentMethod = (cm["paymentMethod"] as? String) ?: paymentMethod,
            status = (cm["status"] as? String) ?: "PENDING_PAYMENT",
            paymentStatus = (cm["paymentStatus"] as? String) ?: "PENDING",
            paymentId = cm["paymentId"] as? String,
            totalPayablePaise = (cm["totalPayablePaise"] as? Number)?.toLong() ?: 0L,
            totalDepositPaise = (cm["totalDepositPaise"] as? Number)?.toLong() ?: 0L,
            destinationPinCode = cm["destinationPinCode"] as? String,
            deliveryAddress = (cm["deliveryAddress"] as? String).orEmpty(),
            reservationExpiresAt = (cm["reservationExpiresAt"] as? Number)?.toLong() ?: 0L,
            createdAt = (cm["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    suspend fun expireCheckoutBackend(checkoutId: String, reason: String): Result<Unit> = runCatching {
        functions.getHttpsCallable("expireCheckout")
            .call(hashMapOf("checkoutId" to checkoutId, "reason" to reason))
            .await()
        Unit
    }

    suspend fun createCheckoutPaymentOrderBackend(
        checkoutId: String,
        paymentMethod: String = "ONLINE_ESCROW",
        paymentChannel: String = "UPI"
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "checkoutId" to checkoutId,
            "paymentMethod" to paymentMethod,
            "paymentChannel" to paymentChannel
        )
        val result = functions.getHttpsCallable("createPaymentOrder").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    fun observeCheckoutsForUser(uid: String): Flow<List<CheckoutOrderRecord>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("checkouts")
            .whereEqualTo("takerId", uid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(CheckoutOrderRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun getBookingTimelineRecords(bookingId: String): Result<List<BookingEventRecord>> = runCatching {
        val rawEvents = getBookingTimelineBackend(bookingId).getOrThrow()
        rawEvents.map { ev ->
            BookingEventRecord(
                id = (ev["id"] as? String).orEmpty(),
                bookingId = (ev["bookingId"] as? String) ?: bookingId,
                eventType = (ev["eventType"] as? String).orEmpty(),
                fromStatus = ev["fromStatus"] as? String,
                toStatus = (ev["toStatus"] as? String).orEmpty(),
                actorRole = (ev["actorRole"] as? String).orEmpty(),
                summary = (ev["summary"] as? String).orEmpty(),
                createdAt = (ev["createdAt"] as? Number)?.toLong() ?: 0L
            )
        }
    }

    fun observeDepositForBooking(bookingId: String): Flow<SecurityDepositRecord?> = callbackFlow {
        if (bookingId.isBlank()) {
            trySend(null)
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("securityDeposits").document(bookingId)
            .addSnapshotListener { snap, _ ->
                val rec = if (snap != null && snap.exists()) {
                    runCatching { snap.toObject(SecurityDepositRecord::class.java)?.copy(id = snap.id) }.getOrNull()
                } else null
                trySend(rec)
            }
        awaitClose { reg.remove() }
    }

    fun observeReturnRequestsForBooking(bookingId: String): Flow<List<ReturnRequestRecord>> = callbackFlow {
        if (bookingId.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("returnRequests")
            .whereEqualTo("bookingId", bookingId)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(ReturnRequestRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeInspectionForBooking(bookingId: String): Flow<ReturnInspectionRecord?> = callbackFlow {
        if (bookingId.isBlank()) {
            trySend(null)
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("returnInspections")
            .whereEqualTo("bookingId", bookingId)
            .limit(1)
            .addSnapshotListener { snap, _ ->
                val doc = snap?.documents?.firstOrNull()
                val rec = doc?.let {
                    runCatching { it.toObject(ReturnInspectionRecord::class.java)?.copy(id = it.id) }.getOrNull()
                }
                trySend(rec)
            }
        awaitClose { reg.remove() }
    }

    // ==========================================
    // PHASE 10: OWNER STUDIO INVENTORY, DELIVERY TRACKING, ONBOARDING & DISPUTES
    // ==========================================

    suspend fun updateInventoryBackend(
        itemId: String,
        totalStock: Int,
        underMaintenanceStock: Int,
        damagedUnavailableStock: Int,
        inventoryStatus: String,
        reason: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "itemId" to itemId.trim(),
            "totalStock" to totalStock,
            "underMaintenanceStock" to underMaintenanceStock,
            "damagedUnavailableStock" to damagedUnavailableStock,
            "inventoryStatus" to inventoryStatus.trim().uppercase(),
            "reason" to reason.trim().ifBlank { "Owner inventory adjustment" }
        )
        val result = try {
            functions.getHttpsCallable("updateInventory").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Inventory",
                    throwable = fnEx,
                    functionName = "updateInventory"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun updateDeliveryTrackingBackend(
        bookingId: String,
        deliveryStatus: String,
        assignedPartnerName: String = "",
        trackingId: String = "",
        proofImageUrl: String = "",
        failureReason: String = "",
        notes: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId.trim(),
            "deliveryStatus" to deliveryStatus.trim().uppercase(),
            "assignedPartnerName" to assignedPartnerName.trim(),
            "trackingId" to trackingId.trim(),
            "proofImageUrl" to proofImageUrl.trim(),
            "failureReason" to failureReason.trim(),
            "notes" to notes.trim()
        )
        val result = try {
            functions.getHttpsCallable("updateDeliveryTracking").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Delivery Tracking",
                    throwable = fnEx,
                    functionName = "updateDeliveryTracking"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun submitPayoutOnboardingBackend(
        accountHolderName: String,
        bankAccountNumber: String,
        ifscCode: String,
        upiId: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "accountHolderName" to accountHolderName.trim(),
            "bankAccountNumber" to bankAccountNumber.trim(),
            "ifscCode" to ifscCode.trim().uppercase(),
            "upiId" to upiId.trim()
        )
        val result = try {
            functions.getHttpsCallable("submitPayoutOnboarding").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Submit Payout Onboarding",
                    throwable = fnEx,
                    functionName = "submitPayoutOnboarding"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun reconcileSettlementBackend(settlementId: String): Result<Map<String, Any>> = runCatching {
        val result = functions.getHttpsCallable("reconcileSettlement")
            .call(hashMapOf("settlementId" to settlementId))
            .await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    fun observeInventoryAuditLogsForOwner(ownerUid: String): Flow<List<InventoryAuditLogRecord>> = callbackFlow {
        if (ownerUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("inventoryAuditLogs")
            .whereEqualTo("ownerId", ownerUid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(InventoryAuditLogRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeDisputesForOwner(ownerUid: String): Flow<List<DisputeRecord>> = callbackFlow {
        if (ownerUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("disputes")
            .whereEqualTo("vendorId", ownerUid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(DisputeRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeDamageClaimsForOwner(ownerUid: String): Flow<List<DamageClaim>> = callbackFlow {
        if (ownerUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("damageClaims")
            .whereEqualTo("vendorId", ownerUid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(DamageClaim::class.java)?.copy(claimId = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    // ==========================================
    // PHASE 12: RETURN INSPECTION RESPONSE, SETTLEMENT & DISPUTE CENTRE
    // ==========================================

    suspend fun respondToReturnInspectionBackend(
        inspectionId: String,
        decision: String,
        notes: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "inspectionId" to inspectionId.trim(),
            "decision" to decision.trim().uppercase(),
            "notes" to notes.trim()
        )
        val result = try {
            functions.getHttpsCallable("respondToReturnInspection").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Respond to Return Inspection",
                    throwable = fnEx,
                    functionName = "respondToReturnInspection"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun settleSecurityDepositBackend(
        bookingId: String,
        idempotencyKey: String = "settle_$bookingId"
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId.trim(),
            "idempotencyKey" to idempotencyKey.trim()
        )
        val result = try {
            functions.getHttpsCallable("settleSecurityDeposit").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Settle Security Deposit",
                    throwable = fnEx,
                    functionName = "settleSecurityDeposit"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun createDisputeBackend(
        bookingId: String,
        category: String,
        reason: String,
        description: String,
        disputedAmountPaise: Long,
        evidenceImages: List<String> = emptyList()
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "bookingId" to bookingId.trim(),
            "category" to category.trim().uppercase(),
            "reason" to reason.trim(),
            "description" to description.trim().ifBlank { reason.trim() },
            "disputedAmountPaise" to disputedAmountPaise.coerceAtLeast(0L),
            "evidenceImages" to evidenceImages
        )
        val result = try {
            functions.getHttpsCallable("createDispute").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Create Dispute",
                    throwable = fnEx,
                    functionName = "createDispute"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun submitDisputeEvidenceBackend(
        disputeId: String,
        notes: String,
        evidenceImages: List<String> = emptyList()
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "disputeId" to disputeId.trim(),
            "notes" to notes.trim(),
            "evidenceImages" to evidenceImages
        )
        val result = try {
            functions.getHttpsCallable("submitDisputeEvidence").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Submit Dispute Evidence",
                    throwable = fnEx,
                    functionName = "submitDisputeEvidence"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun respondToDisputeBackend(
        disputeId: String,
        response: String,
        evidenceImages: List<String> = emptyList()
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "disputeId" to disputeId.trim(),
            "response" to response.trim(),
            "evidenceImages" to evidenceImages
        )
        val result = try {
            functions.getHttpsCallable("respondToDispute").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Respond to Dispute",
                    throwable = fnEx,
                    functionName = "respondToDispute"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun resolveDisputeBackend(
        disputeId: String,
        decision: String,
        approvedDeductionPaise: Long = 0L,
        resolutionSummary: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "disputeId" to disputeId.trim(),
            "decision" to decision.trim().uppercase(),
            "approvedDeductionPaise" to approvedDeductionPaise.coerceAtLeast(0L),
            "resolutionSummary" to resolutionSummary.trim()
        )
        val result = try {
            functions.getHttpsCallable("resolveDispute").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Resolve Dispute",
                    throwable = fnEx,
                    functionName = "resolveDispute"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    fun observeDisputesForBooking(bookingId: String): Flow<List<DisputeRecord>> = callbackFlow {
        if (bookingId.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("disputes")
            .whereEqualTo("bookingId", bookingId)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(DisputeRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeDisputesForBorrower(borrowerUid: String): Flow<List<DisputeRecord>> = callbackFlow {
        if (borrowerUid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("disputes")
            .whereEqualTo("takerId", borrowerUid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(DisputeRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeAllDisputesForAdmin(): Flow<List<DisputeRecord>> = callbackFlow {
        val reg = db.collection("disputes")
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(DisputeRecord::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.createdAt }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    // ==========================================
    // PHASE 13: ADMIN SUPPORT TICKETS, PLATFORM CONFIG & FINANCIAL REPORTS
    // ==========================================

    fun observeSupportTicketsForAdmin(): Flow<List<SupportTicket>> = callbackFlow {
        val reg = ticketsCollection
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(SupportTicket::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.timestamp }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun updateSupportTicketBackend(
        ticketId: String,
        status: String,
        resolutionNotes: String,
        assignedAdminUid: String = "",
        internalNote: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "ticketId" to ticketId.trim(),
            "status" to status.trim().uppercase(),
            "resolutionNotes" to resolutionNotes.trim()
        )
        if (assignedAdminUid.isNotBlank()) payload["assignedAdminUid"] = assignedAdminUid.trim()
        if (internalNote.isNotBlank()) payload["internalNote"] = internalNote.trim()
        val res = try {
            functions.getHttpsCallable("updateSupportTicket").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Support Ticket",
                    throwable = fnEx,
                    functionName = "updateSupportTicket"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        res.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun getPlatformConfigBackend(): Result<PlatformConfigRecord> = runCatching {
        val res = try {
            functions.getHttpsCallable("getPlatformConfig").call().await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Load Platform Config",
                    throwable = fnEx,
                    functionName = "getPlatformConfig"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        val data = res.data as? Map<String, Any> ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val cfg = data["config"] as? Map<String, Any> ?: emptyMap()
        val templates = (cfg["notificationTemplates"] as? Map<*, *>)
            ?.mapNotNull { (k, v) ->
                val key = k as? String ?: return@mapNotNull null
                val value = v as? String ?: return@mapNotNull null
                key to value
            }?.toMap() ?: PlatformConfigRecord().notificationTemplates
        PlatformConfigRecord(
            platformFeePercent = (cfg["platformFeePercent"] as? Number)?.toDouble() ?: 10.0,
            taxRatePercent = (cfg["taxRatePercent"] as? Number)?.toDouble() ?: 0.0,
            codMaxLimitInr = (cfg["codMaxLimitInr"] as? Number)?.toInt() ?: 15000,
            allowedCategories = (cfg["allowedCategories"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            serviceableCities = (cfg["serviceableCities"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            serviceablePinCodes = (cfg["serviceablePinCodes"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            deliveryZones = (cfg["deliveryZones"] as? List<*>)?.mapNotNull { it as? String } ?: PlatformConfigRecord().deliveryZones,
            cancellationPolicyText = (cfg["cancellationPolicyText"] as? String).orEmpty().ifBlank { PlatformConfigRecord().cancellationPolicyText },
            damagePolicyText = (cfg["damagePolicyText"] as? String).orEmpty().ifBlank { PlatformConfigRecord().damagePolicyText },
            notificationTemplates = templates,
            maintenanceMode = cfg["maintenanceMode"] as? Boolean ?: false,
            updatedBy = (cfg["updatedBy"] as? String).orEmpty(),
            updatedAt = (cfg["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }

    suspend fun updatePlatformConfigBackend(
        config: PlatformConfigRecord,
        reason: String
    ): Result<PlatformConfigRecord> = runCatching {
        val payload = hashMapOf<String, Any>(
            "platformFeePercent" to config.platformFeePercent,
            "taxRatePercent" to config.taxRatePercent,
            "codMaxLimitInr" to config.codMaxLimitInr,
            "allowedCategories" to config.allowedCategories,
            "serviceableCities" to config.serviceableCities,
            "serviceablePinCodes" to config.serviceablePinCodes,
            "deliveryZones" to config.deliveryZones,
            "cancellationPolicyText" to config.cancellationPolicyText,
            "damagePolicyText" to config.damagePolicyText,
            "notificationTemplates" to config.notificationTemplates,
            "maintenanceMode" to config.maintenanceMode,
            "reason" to reason.trim().ifBlank { "Platform configuration update" }
        )
        try {
            functions.getHttpsCallable("updatePlatformConfig").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Platform Config",
                    throwable = fnEx,
                    functionName = "updatePlatformConfig"
                ).userFriendlyMessage
            )
        }
        config.copy(updatedAt = System.currentTimeMillis())
    }

    suspend fun getAdminFinancialReportBackend(
        startDateMs: Long = 0L,
        endDateMs: Long = 0L
    ): Result<AdminFinancialReport> = runCatching {
        val payload = hashMapOf<String, Any>()
        if (startDateMs > 0L) payload["startDateMs"] = startDateMs
        if (endDateMs > 0L) payload["endDateMs"] = endDateMs
        val res = try {
            functions.getHttpsCallable("getAdminFinancialReport").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Load Financial Report",
                    throwable = fnEx,
                    functionName = "getAdminFinancialReport"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        val data = res.data as? Map<String, Any> ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val rep = data["report"] as? Map<String, Any> ?: emptyMap()
        val recentPayments = (rep["recentPayments"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            AdminPaymentSummary(
                id = (m["id"] as? String).orEmpty(),
                bookingId = (m["bookingId"] as? String).orEmpty(),
                amountPaise = (m["amountPaise"] as? Number)?.toLong() ?: 0L,
                status = (m["status"] as? String).orEmpty(),
                paymentMethod = (m["paymentMethod"] as? String).orEmpty(),
                providerReference = (m["providerReference"] as? String).orEmpty(),
                timestamp = (m["timestamp"] as? Number)?.toLong() ?: 0L
            )
        } ?: emptyList()
        val recentRefunds = (rep["recentRefunds"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            AdminRefundSummary(
                id = (m["id"] as? String).orEmpty(),
                bookingId = (m["bookingId"] as? String).orEmpty(),
                amountPaise = (m["amountPaise"] as? Number)?.toLong() ?: 0L,
                status = (m["status"] as? String).orEmpty(),
                reason = (m["reason"] as? String).orEmpty(),
                timestamp = (m["timestamp"] as? Number)?.toLong() ?: 0L
            )
        } ?: emptyList()

        AdminFinancialReport(
            grossBookingVolumePaise = (rep["grossBookingVolumePaise"] as? Number)?.toLong() ?: 0L,
            platformRevenuePaise = (rep["platformRevenuePaise"] as? Number)?.toLong() ?: 0L,
            totalCapturedPaise = (rep["totalCapturedPaise"] as? Number)?.toLong() ?: 0L,
            totalRefundedPaise = (rep["totalRefundedPaise"] as? Number)?.toLong() ?: 0L,
            settledPayoutsPaise = (rep["settledPayoutsPaise"] as? Number)?.toLong() ?: 0L,
            pendingPayoutsPaise = (rep["pendingPayoutsPaise"] as? Number)?.toLong() ?: 0L,
            pendingTransactionsPaise = (rep["pendingTransactionsPaise"] as? Number)?.toLong() ?: 0L,
            pendingTransactionsCount = (rep["pendingTransactionsCount"] as? Number)?.toInt() ?: 0,
            codExpectedPaise = (rep["codExpectedPaise"] as? Number)?.toLong() ?: 0L,
            codCollectedPaise = (rep["codCollectedPaise"] as? Number)?.toLong() ?: 0L,
            failedPaymentsCount = (rep["failedPaymentsCount"] as? Number)?.toInt() ?: 0,
            pendingRefundsCount = (rep["pendingRefundsCount"] as? Number)?.toInt() ?: 0,
            openDisputesCount = (rep["openDisputesCount"] as? Number)?.toInt() ?: 0,
            openDisputesEscrowPaise = (rep["openDisputesEscrowPaise"] as? Number)?.toLong() ?: 0L,
            recentPayments = recentPayments,
            recentRefunds = recentRefunds,
            periodStartMs = (rep["periodStartMs"] as? Number)?.toLong() ?: startDateMs,
            periodEndMs = (rep["periodEndMs"] as? Number)?.toLong() ?: endDateMs,
            generatedAt = (rep["generatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    suspend fun updateAdminPermissionsBackend(
        targetUid: String,
        role: String,
        permissions: List<String>,
        assignedArea: String = "",
        reason: String = "Updated by Super Admin",
        revokeSession: Boolean = false
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "targetUid" to targetUid.trim(),
            "role" to role.trim(),
            "permissions" to permissions,
            "reason" to reason.trim(),
            "revokeSession" to revokeSession
        )
        if (assignedArea.isNotBlank()) payload["assignedArea"] = assignedArea.trim()
        val res = try {
            functions.getHttpsCallable("updateAdminPermissions").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Update Admin Permissions",
                    throwable = fnEx,
                    functionName = "updateAdminPermissions"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        res.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun revokeAdminSessionBackend(
        targetUid: String,
        reason: String = "Session revoked by Super Admin"
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "targetUid" to targetUid.trim(),
            "reason" to reason.trim()
        )
        val res = try {
            functions.getHttpsCallable("revokeAdminSession").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Revoke Admin Session",
                    throwable = fnEx,
                    functionName = "revokeAdminSession"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        res.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun inviteAdminBackend(
        email: String,
        fullName: String,
        role: String,
        permissions: List<String>,
        assignedArea: String = "All India"
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>(
            "email" to email.trim().lowercase(),
            "fullName" to fullName.trim(),
            "role" to role.trim(),
            "permissions" to permissions,
            "assignedArea" to assignedArea.trim()
        )
        val res = try {
            functions.getHttpsCallable("inviteAdmin").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Invite Administrator",
                    throwable = fnEx,
                    functionName = "inviteAdmin"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        res.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun getAdminAuditLogsBackend(
        limit: Int = 100,
        actionFilter: String = "",
        resultFilter: String = ""
    ): Result<List<AdminAuditEntry>> = runCatching {
        val payload = hashMapOf<String, Any>("limit" to limit)
        if (actionFilter.isNotBlank()) payload["actionFilter"] = actionFilter.trim()
        if (resultFilter.isNotBlank()) payload["resultFilter"] = resultFilter.trim()
        val res = try {
            functions.getHttpsCallable("getAdminAuditLogs").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = "Load Audit Logs",
                    throwable = fnEx,
                    functionName = "getAdminAuditLogs"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        val data = res.data as? Map<String, Any> ?: emptyMap()
        (data["logs"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            AdminAuditEntry(
                id = (m["id"] as? String).orEmpty(),
                adminId = (m["adminId"] as? String).orEmpty(),
                adminEmail = (m["adminEmail"] as? String).orEmpty(),
                adminRole = (m["adminRole"] as? String).orEmpty(),
                action = (m["action"] as? String).orEmpty(),
                targetId = (m["targetId"] as? String).orEmpty(),
                targetType = (m["targetType"] as? String).orEmpty(),
                details = (m["details"] as? String).orEmpty(),
                result = (m["result"] as? String).orEmpty().ifBlank { "SUCCESS" },
                correlationId = (m["correlationId"] as? String).orEmpty(),
                timestamp = (m["timestamp"] as? Number)?.toLong() ?: 0L
            )
        } ?: emptyList()
    }

    suspend fun runSecurityHardeningMigrationBackend(
        dryRun: Boolean = true
    ): Result<Map<String, Any>> = runCatching {
        val payload = hashMapOf<String, Any>("dryRun" to dryRun)
        val res = try {
            functions.getHttpsCallable("runSecurityHardeningMigration").call(payload).await()
        } catch (fnEx: Exception) {
            throw Exception(
                RentSphereErrorHandler.parseAndLog(
                    operationName = if (dryRun) "Security Migration Dry-Run" else "Apply Security Migration",
                    throwable = fnEx,
                    functionName = "runSecurityHardeningMigration"
                ).userFriendlyMessage
            )
        }
        @Suppress("UNCHECKED_CAST")
        res.data as? Map<String, Any> ?: emptyMap()
    }

    // =========================================================================
    // AUTOMATION, EXPLICIT CONTENT MODERATION & OWNER BOOKING AUTO-ACCEPT
    // =========================================================================

    @Suppress("UNCHECKED_CAST")
    suspend fun getAutomationConfigBackend(): Result<GlobalAutomationConfigRecord> = runCatching {
        val res = functions.getHttpsCallable("getAutomationConfig").call(emptyMap<String, Any>()).await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val cfg = data["config"] as? Map<String, Any> ?: emptyMap()
        GlobalAutomationConfigRecord(
            productAutoApprovalEnabled = cfg["productAutoApprovalEnabled"] as? Boolean ?: false,
            bookingAutoAcceptPlatformEnabled = cfg["bookingAutoAcceptPlatformEnabled"] as? Boolean ?: true,
            explicitContentDetectionEnabled = cfg["explicitContentDetectionEnabled"] as? Boolean ?: true,
            automaticRejectionEnabled = cfg["automaticRejectionEnabled"] as? Boolean ?: true,
            manualReviewQueueEnabled = cfg["manualReviewQueueEnabled"] as? Boolean ?: true,
            moderationConfidenceThreshold = (cfg["moderationConfidenceThreshold"] as? Number)?.toDouble() ?: 0.85,
            notifyOnAutoDecision = cfg["notifyOnAutoDecision"] as? Boolean ?: true,
            moderationProvider = cfg["moderationProvider"] as? String ?: "GOOGLE_CLOUD_VISION_NL",
            updatedAt = (cfg["updatedAt"] as? Number)?.toLong() ?: 0L,
            updatedBy = cfg["updatedBy"] as? String ?: ""
        )
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun updateAutomationConfigBackend(
        config: GlobalAutomationConfigRecord
    ): Result<GlobalAutomationConfigRecord> = runCatching {
        val payload = hashMapOf<String, Any>(
            "productAutoApprovalEnabled" to config.productAutoApprovalEnabled,
            "bookingAutoAcceptPlatformEnabled" to config.bookingAutoAcceptPlatformEnabled,
            "explicitContentDetectionEnabled" to config.explicitContentDetectionEnabled,
            "automaticRejectionEnabled" to config.automaticRejectionEnabled,
            "manualReviewQueueEnabled" to config.manualReviewQueueEnabled,
            "moderationConfidenceThreshold" to config.moderationConfidenceThreshold,
            "notifyOnAutoDecision" to config.notifyOnAutoDecision,
            "moderationProvider" to config.moderationProvider
        )
        val res = functions.getHttpsCallable("updateAutomationConfig").call(payload).await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val cfg = data["config"] as? Map<String, Any> ?: emptyMap()
        config.copy(
            moderationConfidenceThreshold = (cfg["moderationConfidenceThreshold"] as? Number)?.toDouble()
                ?: config.moderationConfidenceThreshold,
            updatedAt = (cfg["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            updatedBy = cfg["updatedBy"] as? String ?: config.updatedBy
        )
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun getAutomationAuditHistoryBackend(limit: Int = 40): Result<List<AutomationAuditEntry>> = runCatching {
        val res = functions.getHttpsCallable("getAutomationAuditHistory").call(hashMapOf("limit" to limit)).await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val list = data["entries"] as? List<Map<String, Any>> ?: emptyList()
        list.map { e ->
            AutomationAuditEntry(
                id = e["id"] as? String ?: "",
                actorUid = e["actorUid"] as? String ?: "",
                actorEmail = e["actorEmail"] as? String ?: "",
                actorRole = e["actorRole"] as? String ?: "",
                action = e["action"] as? String ?: "",
                targetId = e["targetId"] as? String ?: "",
                targetType = e["targetType"] as? String ?: "",
                summary = e["summary"] as? String ?: "",
                timestamp = (e["timestamp"] as? Number)?.toLong() ?: 0L
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun getOwnerAutoAcceptSettingsBackend(): Result<OwnerAutoAcceptSettingsRecord> = runCatching {
        val res = functions.getHttpsCallable("getOwnerAutoAcceptSettings").call(emptyMap<String, Any>()).await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val s = data["settings"] as? Map<String, Any> ?: emptyMap()
        val platformAvailable = data["platformAutoAcceptEnabled"] as? Boolean ?: true
        OwnerAutoAcceptSettingsRecord(
            ownerUid = s["ownerUid"] as? String ?: "",
            autoAcceptEnabled = s["autoAcceptEnabled"] as? Boolean ?: false,
            eligibleCategories = (s["eligibleCategories"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
            eligibleItemIds = (s["eligibleItemIds"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
            minRentalHours = (s["minRentalHours"] as? Number)?.toInt() ?: 24,
            maxRentalHours = (s["maxRentalHours"] as? Number)?.toInt() ?: 720,
            minNoticeHours = (s["minNoticeHours"] as? Number)?.toInt() ?: 0,
            minRemainingStockBuffer = (s["minRemainingStockBuffer"] as? Number)?.toInt() ?: 0,
            allowedDeliveryMethods = (s["allowedDeliveryMethods"] as? List<*>)?.mapNotNull { it?.toString() }
                ?.ifEmpty { listOf("CUSTOMER_PICKUP", "VENDOR_DELIVERY", "COURIER_DELIVERY") }
                ?: listOf("CUSTOMER_PICKUP", "VENDOR_DELIVERY", "COURIER_DELIVERY"),
            platformAutoAcceptEnabled = platformAvailable,
            updatedAt = (s["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun updateOwnerAutoAcceptSettingsBackend(
        settings: OwnerAutoAcceptSettingsRecord
    ): Result<OwnerAutoAcceptSettingsRecord> = runCatching {
        val payload = hashMapOf<String, Any>(
            "autoAcceptEnabled" to settings.autoAcceptEnabled,
            "eligibleCategories" to settings.eligibleCategories,
            "eligibleItemIds" to settings.eligibleItemIds,
            "minRentalHours" to settings.minRentalHours,
            "maxRentalHours" to settings.maxRentalHours,
            "minNoticeHours" to settings.minNoticeHours,
            "minRemainingStockBuffer" to settings.minRemainingStockBuffer,
            "allowedDeliveryMethods" to settings.allowedDeliveryMethods
        )
        val res = functions.getHttpsCallable("updateOwnerAutoAcceptSettings").call(payload).await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val s = data["settings"] as? Map<String, Any> ?: emptyMap()
        settings.copy(
            autoAcceptEnabled = s["autoAcceptEnabled"] as? Boolean ?: settings.autoAcceptEnabled,
            updatedAt = (s["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    suspend fun submitListingAppealBackend(itemId: String, reason: String): Result<Unit> = runCatching {
        functions.getHttpsCallable("submitListingAppeal")
            .call(hashMapOf("itemId" to itemId, "reason" to reason.trim()))
            .await()
        Unit
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun getAdminModerationQueueBackend(bucket: String = "ALL"): Result<List<ModerationQueueRecord>> = runCatching {
        val res = functions.getHttpsCallable("getAdminModerationQueue")
            .call(hashMapOf("bucket" to bucket, "limit" to 60))
            .await()
        val data = res.data as? Map<String, Any> ?: emptyMap()
        val records = data["records"] as? List<Map<String, Any>> ?: emptyList()
        records.map { r ->
            ModerationQueueRecord(
                id = r["id"] as? String ?: "",
                itemId = r["itemId"] as? String ?: "",
                ownerId = r["ownerId"] as? String ?: "",
                itemTitle = r["itemTitle"] as? String ?: "",
                itemCategory = r["itemCategory"] as? String ?: "",
                imageUrls = (r["imageUrls"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                decision = r["decision"] as? String ?: "MANUAL_REVIEW",
                queueBucket = r["queueBucket"] as? String ?: "PENDING",
                moderationStatus = r["moderationStatus"] as? String ?: "PENDING_REVIEW",
                classification = r["classification"] as? String ?: "",
                categoriesFlagged = (r["categoriesFlagged"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                confidenceScore = (r["confidenceScore"] as? Number)?.toDouble(),
                provider = r["provider"] as? String ?: "",
                providerStatus = r["providerStatus"] as? String ?: "",
                reason = r["reason"] as? String ?: "",
                appealStatus = r["appealStatus"] as? String ?: "NONE",
                appealReason = r["appealReason"] as? String ?: "",
                overriddenByAdmin = r["overriddenByAdmin"] as? Boolean ?: false,
                reviewReason = r["reviewReason"] as? String ?: "",
                createdAt = (r["createdAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (r["updatedAt"] as? Number)?.toLong() ?: 0L
            )
        }
    }

    suspend fun reviewModerationDecisionBackend(
        itemId: String,
        decision: String,
        reviewReason: String
    ): Result<Unit> = runCatching {
        functions.getHttpsCallable("reviewModerationDecision")
            .call(
                hashMapOf(
                    "itemId" to itemId,
                    "decision" to decision,
                    "reviewReason" to reviewReason.trim()
                )
            )
            .await()
        Unit
    }
}
