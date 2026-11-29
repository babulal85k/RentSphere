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
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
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

    /** Real-time stream of all approved & available rental items for borrowers/takers */
    fun observeItems(): Flow<List<RentalItem>> = callbackFlow {
        val registration = itemsCollection
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(RentalItem::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.filter { it.isAvailable && it.isApprovedByAdmin }
                .orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of all items for Admin governance (approved + pending approval) */
    fun observeAllItemsForAdmin(): Flow<List<RentalItem>> = callbackFlow {
        val registration = itemsCollection.addSnapshotListener { snapshot, error ->
            if (error != null) {
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { doc ->
                runCatching { doc.toObject(RentalItem::class.java)?.copy(id = doc.id) }.getOrNull()
            }.orEmpty()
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
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(RentalItem::class.java)?.copy(id = doc.id) }.getOrNull()
                }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Real-time stream of bookings visible to Taker, Renter (owner), Admin, or Super Admin */
    fun observeBookingsForUser(user: UserProfile): Flow<List<BookingRequest>> = callbackFlow {
        val query: Query = when (user.role) {
            UserRole.ADMIN, UserRole.SUPER_ADMIN -> bookingsCollection
            UserRole.RENTER -> bookingsCollection.whereEqualTo("ownerId", user.uid)
            UserRole.TAKER -> bookingsCollection.whereEqualTo("takerId", user.uid)
        }

        val registration = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { doc ->
                runCatching { doc.toObject(BookingRequest::class.java)?.copy(id = doc.id) }.getOrNull()
            }?.sortedBy { if (it.createdAt > 0L) it.createdAt else Long.MAX_VALUE }.orEmpty()
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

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

    /** Real-time stream of all reviews across items */
    fun observeAllReviews(): Flow<List<ItemReview>> = callbackFlow {
        val registration = reviewsCollection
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

    /** Real-time stream of notifications dispatched to user */
    fun observeNotificationsForUser(userEmail: String): Flow<List<EmailNotification>> = callbackFlow {
        val cleanEmail = userEmail.trim().lowercase()
        val registration = notificationsCollection
            .whereEqualTo("recipientEmail", cleanEmail)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching { doc.toObject(EmailNotification::class.java)?.copy(id = doc.id) }.getOrNull()
                }?.sortedByDescending { it.timestamp }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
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
        rentalSettings: ProductRentalSettings? = null
    ): Result<Unit> = runCatching {
        val docRef = itemsCollection.document()
        val primaryImage = imageUrls.firstOrNull { it.isNotBlank() } ?: ""
        val item = RentalItem(
            id = docRef.id,
            ownerId = owner.uid,
            ownerName = owner.fullName.ifBlank { owner.phoneOrEmail },
            ownerEmail = owner.phoneOrEmail.trim().lowercase(),
            title = title.trim(),
            category = category.trim().ifBlank { "Electronics" },
            description = description.trim(),
            dailyRateInr = dailyRateInr,
            securityDepositInr = securityDepositInr,
            city = owner.city,
            state = owner.state,
            latitude = owner.latitude,
            longitude = owner.longitude,
            maxSupportedScope = maxSupportedScope,
            isAvailable = true,
            isApprovedByAdmin = owner.role == UserRole.ADMIN, // Admins auto-approve, renters go to moderation
            imageUrl = primaryImage,
            imageUrls = imageUrls.filter { it.isNotBlank() },
            totalStock = totalStock,
            underMaintenanceStock = underMaintenanceStock,
            damagedUnavailableStock = damagedUnavailableStock,
            inventoryLocation = inventoryLocation.ifBlank { owner.address },
            inventoryStatus = "ACTIVE",
            allowCustomerPickup = allowCustomerPickup,
            allowVendorDelivery = allowVendorDelivery,
            allowCourierDelivery = allowCourierDelivery,
            maxVendorDeliveryDistanceKm = maxVendorDeliveryDistanceKm,
            vendorDeliveryFeeInr = vendorDeliveryFeeInr,
            pickupAddress = pickupAddress.ifBlank { owner.address },
            pickupPinCode = pickupPinCode,
            serviceablePinCodes = serviceablePinCodes.map { it.trim() }.filter { it.isNotBlank() },
            serviceableDistricts = serviceableDistricts.map { it.trim() }.filter { it.isNotBlank() },
            serviceableStates = serviceableStates.map { it.trim() }.filter { it.isNotBlank() },
            allowDistrictWideDelivery = allowDistrictWideDelivery,
            allowStateWideDelivery = allowStateWideDelivery,
            rentalSettings = rentalSettings ?: ProductRentalSettings()
        )
        docRef.set(item).await()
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
        val primaryImage = imageUrls.firstOrNull { it.isNotBlank() } ?: ""
        val updates = mutableMapOf<String, Any>(
            "title" to title.trim(),
            "category" to category.trim().ifBlank { "Electronics" },
            "description" to description.trim(),
            "dailyRateInr" to dailyRateInr,
            "securityDepositInr" to securityDepositInr,
            "maxSupportedScope" to maxSupportedScope.name,
            "imageUrl" to primaryImage,
            "imageUrls" to imageUrls.filter { it.isNotBlank() },
            "totalStock" to totalStock,
            "underMaintenanceStock" to underMaintenanceStock,
            "damagedUnavailableStock" to damagedUnavailableStock,
            "inventoryLocation" to inventoryLocation.trim(),
            "inventoryStatus" to inventoryStatus.trim(),
            "allowCustomerPickup" to allowCustomerPickup,
            "allowVendorDelivery" to allowVendorDelivery,
            "allowCourierDelivery" to allowCourierDelivery,
            "maxVendorDeliveryDistanceKm" to maxVendorDeliveryDistanceKm,
            "vendorDeliveryFeeInr" to vendorDeliveryFeeInr,
            "pickupAddress" to pickupAddress.trim(),
            "pickupPinCode" to pickupPinCode.trim(),
            "serviceablePinCodes" to serviceablePinCodes.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableDistricts" to serviceableDistricts.map { it.trim() }.filter { it.isNotBlank() },
            "serviceableStates" to serviceableStates.map { it.trim() }.filter { it.isNotBlank() },
            "allowDistrictWideDelivery" to allowDistrictWideDelivery,
            "allowStateWideDelivery" to allowStateWideDelivery
        )
        if (rentalSettings != null) {
            updates["rentalSettings"] = rentalSettings
        }
        itemsCollection.document(itemId).update(updates).await()
    }

    suspend fun deleteRentalItem(itemId: String, actor: UserProfile? = null, itemTitle: String = ""): Result<Unit> = runCatching {
        itemsCollection.document(itemId).delete().await()
        actor?.let {
            recordAdminActivity(it, "DELETE_ITEM", itemId, itemTitle, "ITEM", "Permanently deleted asset listing")
        }
    }

    suspend fun approveRentalItem(itemId: String, actor: UserProfile? = null, itemTitle: String = ""): Result<Unit> = runCatching {
        itemsCollection.document(itemId).update(
            mapOf(
                "approvedByAdmin" to true,
                "isAvailable" to true
            )
        ).await()
        actor?.let {
            recordAdminActivity(it, "APPROVE_ITEM", itemId, itemTitle, "ITEM", "Approved asset for public search")
        }
    }

    suspend fun rejectRentalItem(itemId: String, actor: UserProfile? = null, itemTitle: String = ""): Result<Unit> = runCatching {
        itemsCollection.document(itemId).update(
            mapOf(
                "approvedByAdmin" to false,
                "isAvailable" to false
            )
        ).await()
        actor?.let {
            recordAdminActivity(it, "REJECT_ITEM", itemId, itemTitle, "ITEM", "Revoked / declined asset listing")
        }
    }

    suspend fun banUser(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> = runCatching {
        usersCollection.document(user.uid).update(
            mapOf(
                "isBanned" to true,
                "banReason" to reason.trim().ifBlank { "Account suspended for community guideline violations" }
            )
        ).await()
        actor?.let {
            recordAdminActivity(it, "BAN_USER", user.uid, user.fullName, "USER", "Suspended ${user.role.name}. Reason: $reason")
        }
        dispatchNotification(
            recipientEmail = user.phoneOrEmail,
            subject = "Account Suspended by RentSphere",
            body = "Your account has been suspended by Platform Governance. Reason: $reason",
            eventType = "ACCOUNT_BANNED"
        )
    }

    suspend fun unbanUser(user: UserProfile, actor: UserProfile? = null): Result<Unit> = runCatching {
        usersCollection.document(user.uid).update(
            mapOf(
                "isBanned" to false,
                "banReason" to ""
            )
        ).await()
        actor?.let {
            recordAdminActivity(it, "UNBAN_USER", user.uid, user.fullName, "USER", "Reinstated ${user.role.name} access")
        }
        dispatchNotification(
            recipientEmail = user.phoneOrEmail,
            subject = "Account Reinstated",
            body = "Your RentSphere account access has been fully restored by Platform Governance.",
            eventType = "ACCOUNT_UNBANNED"
        )
    }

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

    /** Secure server-side calculation of real-time platform metrics */
    suspend fun getAdminDashboardStats(): Result<AdminDashboardStats> = runCatching {
        val callable = functions.getHttpsCallable("getAdminDashboard")
        val res = callable.call().await()
        val data = res.getData() as? Map<*, *> ?: error("Invalid response from getAdminDashboard")
        AdminDashboardStats(
            totalVendors = (data["totalVendors"] as? Number)?.toInt() ?: 0,
            totalCustomers = (data["totalCustomers"] as? Number)?.toInt() ?: 0,
            activeBookings = (data["activeBookings"] as? Number)?.toInt() ?: 0,
            pendingVendorApprovals = (data["pendingVendorApprovals"] as? Number)?.toInt() ?: 0,
            totalPlatformCommission = (data["totalPlatformCommission"] as? Number)?.toInt() ?: 0,
            pendingPayouts = (data["pendingPayouts"] as? Number)?.toInt() ?: 0,
            openDisputes = (data["openDisputes"] as? Number)?.toInt() ?: 0,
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
            Log.w("RentSphereAdmin", "createAdmin Cloud Function call failed (${e.message}). Falling back to direct Super Admin provisioning...")

            val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
                ?: throw e

            val secondaryApp = FirebaseApp.getApps(appContext).find { it.name == "AdminProvisionerApp" }
                ?: FirebaseApp.initializeApp(appContext, FirebaseApp.getInstance().options, "AdminProvisionerApp")
            val secondaryAuth = FirebaseAuth.getInstance(secondaryApp)

            val newAdminUid = try {
                val authResult = secondaryAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val createdUid = authResult.user?.uid ?: UUID.randomUUID().toString()
                secondaryAuth.signOut()
                createdUid
            } catch (authEx: Exception) {
                val existing = usersCollection.whereEqualTo("phoneOrEmail", cleanEmail).get().await()
                if (!existing.isEmpty) {
                    existing.documents.first().id
                } else {
                    throw authEx
                }
            }

            val effectiveArea = assignedArea.trim().ifBlank {
                "${city.trim()}, ${state.trim()}".trim().trim(',').ifBlank { "Bengaluru, Karnataka" }
            }

            val effectivePermissions = if (permissions.isNotEmpty()) permissions else listOf(
                AdminPermission.APPROVE_KYC,
                AdminPermission.RE_KYC,
                AdminPermission.MODERATE_ITEMS,
                AdminPermission.BAN_USERS,
                AdminPermission.RESOLVE_DISPUTES
            )

            // 1. Mirror to users/{uid} for app UI and profile inspection
            val adminProfile = UserProfile(
                uid = newAdminUid,
                fullName = cleanName,
                phoneOrEmail = cleanEmail,
                phoneNumber = phone.trim(),
                role = UserRole.ADMIN,
                city = city.trim().ifBlank { "Bengaluru" },
                state = state.trim().ifBlank { "Karnataka" },
                assignedArea = effectiveArea,
                kycVerified = true,
                kycStatus = "VERIFIED",
                kycDocumentType = documentType.trim().ifBlank { "Aadhaar Card" },
                kycDocumentNumber = documentNumber.trim().ifBlank { "DOC-" + (100000..999999).random() },
                kycDocumentImageUrl = if (documentImageUrl.isNotBlank()) documentImageUrl.trim() else "https://picsum.photos/seed/admin_kyc/800/600",
                kycSubmittedTimestamp = System.currentTimeMillis(),
                adminPermissions = effectivePermissions,
                adminLevel = role.uppercase()
            )
            usersCollection.document(newAdminUid).set(adminProfile).await()

            // 2. Write to adminUsers/{uid} directory (real-time stream for Super Admin)
            val newAdminRecord = AdminUserRecord(
                uid = newAdminUid,
                email = cleanEmail,
                fullName = cleanName,
                role = role,
                department = department.ifBlank { "Operations" },
                permissions = effectivePermissions,
                status = "ACTIVE",
                mfaEnrolled = false,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                lastLoginAt = 0L,
                createdBy = superAdminActor?.uid ?: "super_admin"
            )
            adminUsersCollection.document(newAdminUid).set(newAdminRecord).await()

            // 3. Record Admin Activity Audit
            superAdminActor?.let { actor ->
                recordAdminActivity(
                    adminActor = actor,
                    action = "PROVISION_ADMIN_KYC",
                    targetId = newAdminUid,
                    targetName = cleanName,
                    targetType = "ADMIN",
                    details = "Provisioned Administrator [$cleanName] ($cleanEmail) with Role: $role in $effectiveArea"
                )
            }

            // 4. Dispatch welcome notification
            dispatchNotification(
                recipientEmail = cleanEmail,
                subject = "Platform Administrator Credentials Provisioned",
                body = """
                    Hello $cleanName,

                    You have been officially provisioned as a RentSphere Platform Administrator.
                    - Role: $role
                    - Department: ${department.ifBlank { "Operations" }}
                    - Assigned Area: $effectiveArea

                    You can now log in using your email and temporary password to access the Admin Command Console.
                """.trimIndent(),
                eventType = "APPROVED"
            )

            newAdminRecord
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
            val isNotDeployed = e is com.google.firebase.functions.FirebaseFunctionsException &&
                    e.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND
            if (isNotDeployed) {
                Log.w("RentSphereAuth", "suspendAdmin not deployed. Updating users/$cleanUid directly...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "isBanned" to suspend,
                        "banReason" to if (suspend) reason else "",
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
        }
        Unit
    }

    /** Super Admin assigns an administrator role via trusted Cloud Function */
    suspend fun assignAdminRoleViaCloudFunction(
        targetUid: String,
        newRole: String,
        department: String = "",
        permissions: List<String> = emptyList()
    ): Result<Unit> = runCatching {
        val cleanUid = targetUid.trim()
        require(cleanUid.isNotBlank()) { "Target UID cannot be blank." }
        val callable = functions.getHttpsCallable("assignAdminRole")
        val payload = mapOf(
            "targetUid" to cleanUid,
            "newRole" to newRole,
            "department" to department,
            "customPermissions" to permissions
        )
        try {
            callable.call(payload).await()
        } catch (e: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Assign Administrator Role",
                throwable = e,
                targetUid = cleanUid,
                functionName = "assignAdminRole"
            )
            val isNotDeployed = e is com.google.firebase.functions.FirebaseFunctionsException &&
                    e.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND
            if (isNotDeployed) {
                Log.w("RentSphereAuth", "assignAdminRole not deployed. Updating users/$cleanUid directly...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "role" to UserRole.ADMIN.name,
                        "adminLevel" to newRole.uppercase(),
                        "adminPermissions" to permissions,
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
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
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "suspendPlatformAccount not deployed. Updating users/$cleanUid directly...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "status" to "SUSPENDED",
                        "isSuspended" to true,
                        "suspensionReason" to reason,
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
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
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "banPlatformAccount not deployed. Updating users/$cleanUid directly...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "status" to "BANNED",
                        "isBanned" to true,
                        "banReason" to reason,
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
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
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "reactivatePlatformAccount not deployed. Updating users/$cleanUid directly...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "status" to "ACTIVE",
                        "isSuspended" to false,
                        "isBanned" to false,
                        "suspensionReason" to "",
                        "banReason" to "",
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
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
        val doc = adminLogsCollection.document()
        val log = AdminActivityLog(
            id = doc.id,
            adminId = adminActor.uid,
            adminName = adminActor.fullName.ifBlank { adminActor.phoneOrEmail },
            adminEmail = adminActor.phoneOrEmail,
            adminRole = adminActor.role.name,
            action = action,
            targetId = targetId,
            targetName = targetName,
            targetType = targetType,
            details = details,
            timestamp = System.currentTimeMillis()
        )
        doc.set(log).await()
    }

    suspend fun updateAdminPermissions(
        adminActor: UserProfile,
        targetAdmin: UserProfile,
        permissions: List<String>,
        adminLevel: String,
        assignedArea: String = targetAdmin.assignedArea
    ): Result<Unit> = runCatching {
        val cleanArea = assignedArea.trim().ifBlank { targetAdmin.city.ifBlank { targetAdmin.state } }
        usersCollection.document(targetAdmin.uid).update(
            mapOf(
                "adminPermissions" to permissions,
                "adminLevel" to adminLevel,
                "assignedArea" to cleanArea
            )
        ).await()
        recordAdminActivity(
            adminActor = adminActor,
            action = "UPDATE_ADMIN_PERMISSIONS",
            targetId = targetAdmin.uid,
            targetName = targetAdmin.fullName,
            targetType = "ADMIN",
            details = "Updated permissions: [${permissions.joinToString()}] at $adminLevel, Assigned Area: $cleanArea"
        )
        dispatchNotification(
            recipientEmail = targetAdmin.phoneOrEmail,
            subject = "RentSphere Admin Permissions & Area Updated",
            body = "Your administrative access levels have been updated by Super Super Admin. Area: $cleanArea, Permissions: ${permissions.joinToString()}",
            eventType = "APPROVED"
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
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin has authority to provision new platform administrators."
        }
        val cleanEmail = email.trim().lowercase()
        val cleanName = fullName.trim()
        require(cleanName.isNotBlank()) { "Administrator full name is required." }
        require(cleanEmail.isNotBlank()) { "Administrator email is required." }
        require(password.length >= 6) { "Password must be at least 6 characters." }
        require(documentNumber.trim().isNotBlank()) { "Mandatory KYC document number is required." }

        val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
            ?: throw IllegalStateException("Application context unavailable for authentication setup.")

        val secondaryApp = FirebaseApp.getApps(appContext).find { it.name == "AdminProvisionerApp" }
            ?: FirebaseApp.initializeApp(appContext, FirebaseApp.getInstance().options, "AdminProvisionerApp")
        val secondaryAuth = FirebaseAuth.getInstance(secondaryApp)

        val newAdminUid = try {
            val authResult = secondaryAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val createdUid = authResult.user?.uid ?: UUID.randomUUID().toString()
            secondaryAuth.signOut()
            createdUid
        } catch (e: Exception) {
            val existing = usersCollection.whereEqualTo("phoneOrEmail", cleanEmail).get().await()
            if (!existing.isEmpty) {
                existing.documents.first().id
            } else {
                throw e
            }
        }

        val effectiveArea = assignedArea.trim().ifBlank {
            "${city.trim()}, ${state.trim()}".trim().trim(',').ifBlank { "Bengaluru, Karnataka" }
        }

        val adminProfile = UserProfile(
            uid = newAdminUid,
            fullName = cleanName,
            phoneOrEmail = cleanEmail,
            role = UserRole.ADMIN,
            city = city.trim().ifBlank { "Bengaluru" },
            state = state.trim().ifBlank { "Karnataka" },
            assignedArea = effectiveArea,
            kycVerified = true,
            kycStatus = "VERIFIED",
            kycDocumentType = documentType.trim().ifBlank { "Aadhaar Card" },
            kycDocumentNumber = documentNumber.trim(),
            kycDocumentImageUrl = documentImageUrl.trim(),
            kycSubmittedTimestamp = System.currentTimeMillis(),
            adminPermissions = if (permissions.isEmpty()) {
                listOf(
                    AdminPermission.APPROVE_KYC,
                    AdminPermission.RE_KYC,
                    AdminPermission.MODERATE_ITEMS,
                    AdminPermission.BAN_USERS,
                    AdminPermission.RESOLVE_DISPUTES
                )
            } else permissions,
            adminLevel = level.ifBlank { "LEVEL_1" }
        )

        usersCollection.document(newAdminUid).set(adminProfile).await()

        recordAdminActivity(
            adminActor = superAdminActor,
            action = "PROVISION_ADMIN_KYC",
            targetId = newAdminUid,
            targetName = cleanName,
            targetType = "ADMIN",
            details = "Provisioned Platform Admin with verified KYC ($documentType: $documentNumber) at Tier: $level, Assigned Area: $effectiveArea"
        )

        dispatchNotification(
            recipientEmail = cleanEmail,
            subject = "Platform Administrator Credentials Provisioned",
            body = """
                Hello $cleanName,

                You have been officially provisioned as a RentSphere Platform Administrator by Super Super Admin.
                
                - Role: Platform Administrator (${adminProfile.adminLevel})
                - KYC Verification: APPROVED ($documentType: ${documentNumber.take(4)}****)
                - Granted Capabilities: [${adminProfile.adminPermissions.joinToString()}]
                
                You can now log in using your email and temporary password to access the Admin Command Console.
            """.trimIndent(),
            eventType = "APPROVED"
        )

        adminProfile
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

        // Attempt 1: Call Cloud Function if available
        var createdUser: UserProfile? = null
        try {
            val callable = functions.getHttpsCallable("createPlatformUserAccount")
            val payload = mapOf(
                "email" to cleanEmail,
                "password" to password,
                "fullName" to cleanName,
                "role" to targetRole.name,
                "phone" to phone.trim(),
                "city" to city.trim().ifBlank { "Bengaluru" },
                "state" to state.trim().ifBlank { "Karnataka" },
                "address" to address.trim(),
                "kycVerified" to isKycVerified
            )
            val res = callable.call(payload).await()
            val data = res.getData() as? Map<*, *>
            val userMap = data?.get("user") as? Map<*, *>
            if (userMap != null) {
                createdUser = UserProfile(
                    uid = userMap["uid"] as? String ?: "",
                    fullName = userMap["fullName"] as? String ?: cleanName,
                    email = cleanEmail,
                    phoneOrEmail = cleanEmail,
                    phoneNumber = phone.trim(),
                    role = targetRole,
                    accountType = accountType,
                    status = "ACTIVE",
                    city = city.trim().ifBlank { "Bengaluru" },
                    state = state.trim().ifBlank { "Karnataka" },
                    address = address.trim(),
                    kycVerified = isKycVerified,
                    kycStatus = if (isKycVerified) "VERIFIED" else "NOT_SUBMITTED",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            }
        } catch (cfError: Exception) {
            Log.w("RentalRepository", "createPlatformUserAccount function call failed, falling back to secondary Auth app: ${cfError.message}")
        }

        // Attempt 2: Fallback to secondary FirebaseApp so logged-in admin is not signed out
        if (createdUser == null) {
            val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
                ?: throw IllegalStateException("Application context unavailable for authentication setup.")

            val secondaryApp = FirebaseApp.getApps(appContext).find { it.name == "UserProvisionerApp" }
                ?: FirebaseApp.initializeApp(appContext, FirebaseApp.getInstance().options, "UserProvisionerApp")
            val secondaryAuth = FirebaseAuth.getInstance(secondaryApp)

            val newUid = try {
                val authResult = secondaryAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val uid = authResult.user?.uid ?: UUID.randomUUID().toString()
                secondaryAuth.signOut()
                uid
            } catch (e: Exception) {
                val existing = usersCollection.whereEqualTo("phoneOrEmail", cleanEmail).get().await()
                if (!existing.isEmpty) {
                    existing.documents.first().id
                } else {
                    throw e
                }
            }

            val profile = UserProfile(
                uid = newUid,
                fullName = cleanName,
                email = cleanEmail,
                phoneOrEmail = cleanEmail,
                phoneNumber = phone.trim(),
                role = targetRole,
                accountType = accountType,
                status = "ACTIVE",
                city = city.trim().ifBlank { "Bengaluru" },
                state = state.trim().ifBlank { "Karnataka" },
                address = address.trim(),
                kycVerified = isKycVerified,
                kycStatus = if (isKycVerified) "VERIFIED" else "NOT_SUBMITTED",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )

            usersCollection.document(newUid).set(profile).await()
            createdUser = profile
        }

        recordAdminActivity(
            adminActor = adminActor,
            action = "CREATE_USER_ACCOUNT",
            targetId = createdUser.uid,
            targetName = cleanName,
            targetType = "USER",
            details = "Admin created ${targetRole.label} account for $cleanName ($cleanEmail) in ${city.ifBlank { "Bengaluru" }}, $state"
        )

        dispatchNotification(
            recipientEmail = cleanEmail,
            subject = "Welcome to RentSphere - Account Created by Administration",
            body = """
                Hello $cleanName,

                Your RentSphere account has been successfully created by our Platform Administration.
                
                - Account Type: ${targetRole.label}
                - Email: $cleanEmail
                - Initial KYC Status: ${if (isKycVerified) "VERIFIED" else "Pending Document Submission"}
                
                You can now log in using your email and password to access RentSphere.
            """.trimIndent(),
            eventType = "APPROVED"
        )

        createdUser
    }

    suspend fun promoteUserToAdmin(
        adminActor: UserProfile,
        targetUser: UserProfile,
        permissions: List<String>,
        level: String
    ): Result<Unit> = runCatching {
        require(adminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can promote users to platform administrators."
        }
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

        // Try trusted Cloud Function first
        val payload = mapOf(
            "targetUid" to cleanUid,
            "newRole" to roleKey,
            "customPermissions" to permissions
        )
        try {
            functions.getHttpsCallable("assignAdminRole").call(payload).await()
        } catch (fnEx: Exception) {
            val parsed = RentSphereErrorHandler.parseAndLog(
                operationName = "Promote User to Admin",
                throwable = fnEx,
                targetUid = cleanUid,
                functionName = "assignAdminRole"
            )
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "assignAdminRole Cloud Function not deployed. Updating users/$cleanUid directly under Super Admin clearance...")
                usersCollection.document(cleanUid).update(
                    mapOf(
                        "role" to UserRole.ADMIN.name,
                        "adminPermissions" to permissions,
                        "adminLevel" to level,
                        "kycVerified" to true,
                        "kycStatus" to "VERIFIED",
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            } else {
                throw Exception(parsed.userFriendlyMessage)
            }
        }

        recordAdminActivity(
            adminActor = adminActor,
            action = "PROMOTE_ADMIN",
            targetId = cleanUid,
            targetName = targetUser.fullName,
            targetType = "USER",
            details = "Promoted user to Platform Admin with permissions [${permissions.joinToString()}] at Tier: $level"
        )
        dispatchNotification(
            recipientEmail = targetUser.phoneOrEmail,
            subject = "Platform Administrator Privileges Granted",
            body = "You have been elevated to Platform Administrator by Super Super Admin with permissions: ${permissions.joinToString()}",
            eventType = "APPROVED"
        )
    }

    suspend fun demoteAdminToUser(
        adminActor: UserProfile,
        targetAdmin: UserProfile
    ): Result<Unit> = runCatching {
        usersCollection.document(targetAdmin.uid).update(
            mapOf(
                "role" to UserRole.TAKER.name,
                "adminPermissions" to emptyList<String>(),
                "adminLevel" to "NONE"
            )
        ).await()
        recordAdminActivity(
            adminActor = adminActor,
            action = "DEMOTE_ADMIN",
            targetId = targetAdmin.uid,
            targetName = targetAdmin.fullName,
            targetType = "ADMIN",
            details = "Revoked administrator credentials"
        )
    }

    suspend fun banAdmin(
        adminActor: UserProfile,
        targetAdmin: UserProfile,
        reason: String
    ): Result<Unit> = runCatching {
        require(targetAdmin.role != UserRole.SUPER_ADMIN) { "Cannot ban Super Super Admin" }
        usersCollection.document(targetAdmin.uid).update(
            mapOf(
                "isBanned" to true,
                "banReason" to reason.trim().ifBlank { "Suspended by Super Super Admin" }
            )
        ).await()
        recordAdminActivity(
            adminActor = adminActor,
            action = "BAN_ADMIN",
            targetId = targetAdmin.uid,
            targetName = targetAdmin.fullName,
            targetType = "ADMIN",
            details = "Suspended administrator. Reason: $reason"
        )
        dispatchNotification(
            recipientEmail = targetAdmin.phoneOrEmail,
            subject = "Administrative Access Suspended",
            body = "Your administrative privileges on RentSphere have been suspended by Super Super Admin. Reason: $reason",
            eventType = "ACCOUNT_BANNED"
        )
    }

    suspend fun unbanAdmin(
        adminActor: UserProfile,
        targetAdmin: UserProfile
    ): Result<Unit> = runCatching {
        usersCollection.document(targetAdmin.uid).update(
            mapOf(
                "isBanned" to false,
                "banReason" to ""
            )
        ).await()
        recordAdminActivity(
            adminActor = adminActor,
            action = "UNBAN_ADMIN",
            targetId = targetAdmin.uid,
            targetName = targetAdmin.fullName,
            targetType = "ADMIN",
            details = "Reinstated administrator credentials"
        )
    }

    suspend fun updateUserLocation(
        uid: String,
        city: String,
        state: String,
        latitude: Double,
        longitude: Double
    ): Result<Unit> = runCatching {
        usersCollection.document(uid).update(
            mapOf(
                "city" to city.trim(),
                "state" to state.trim(),
                "latitude" to latitude,
                "longitude" to longitude
            )
        ).await()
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
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin has root edit authority."
        }
        val isVerified = kycStatus == "VERIFIED"
        val updates = mutableMapOf<String, Any?>(
            "fullName" to fullName.trim(),
            "phoneOrEmail" to phoneOrEmail.trim(),
            "role" to role.name,
            "city" to city.trim(),
            "state" to state.trim(),
            "assignedArea" to assignedArea.trim(),
            "kycStatus" to kycStatus,
            "kycVerified" to isVerified,
            "adminLevel" to adminLevel,
            "adminPermissions" to adminPermissions
        )
        usersCollection.document(targetUid).update(updates).await()
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "ROOT_EDIT_USER",
            targetId = targetUid,
            targetName = fullName,
            targetType = "USER",
            details = "Super Super Admin edited profile: Role=${role.name}, Area=$assignedArea, KYC=$kycStatus, Level=$adminLevel"
        )
    }

    suspend fun deleteUserAccount(
        superAdminActor: UserProfile,
        targetUser: UserProfile,
        reason: String = "Permanently deleted by Super Admin from Root Console"
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can permanently delete user accounts."
        }
        val cleanTargetUid = targetUser.uid.trim()
        require(cleanTargetUid.isNotBlank()) {
            "Target account UID is missing. Cannot delete account without a valid Firebase UID."
        }
        require(cleanTargetUid != superAdminActor.uid) {
            "Self-deletion blocked: You cannot delete your own Super Admin account."
        }
        require(targetUser.role != UserRole.SUPER_ADMIN && targetUser.adminLevel != "MASTER_ROOT") {
            "Action blocked: Cannot delete the master Root Super Super Admin account."
        }

        // Delegate deletion to trusted 2nd Gen backend Cloud Function via Firebase Admin SDK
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

            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w("RentSphereAuth", "Cloud Function deleteAdminAccount not deployed. Attempting authorized direct deletion on users/$cleanTargetUid...")
                try {
                    usersCollection.document(cleanTargetUid).delete().await()
                    recordAdminActivity(
                        adminActor = superAdminActor,
                        action = "DELETE_USER_LOCAL_FALLBACK",
                        targetId = cleanTargetUid,
                        targetName = targetUser.fullName,
                        targetType = targetUser.role.name,
                        details = "Deleted user profile via direct Super Admin clearance (Cloud Function not deployed). Reason: $reason"
                    )
                } catch (fsEx: Exception) {
                    val fsParsed = RentSphereErrorHandler.parseAndLog(
                        operationName = "Direct Firestore Deletion Fallback",
                        throwable = fsEx,
                        targetUid = cleanTargetUid
                    )
                    throw Exception("${parsedError.userFriendlyMessage} Additionally, local database deletion failed: ${fsParsed.userFriendlyMessage}")
                }
            } else {
                throw Exception(parsedError.userFriendlyMessage)
            }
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
        photoUrl: String = ""
    ): Result<Unit> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotBlank()) { "User UID cannot be blank." }
        val cleanName = fullName.trim()
        require(cleanName.isNotBlank()) { "Full name cannot be empty." }

        val cleanEmail = email.trim().lowercase()
        val cleanPhone = phoneNumber.trim()
        val effectiveIdentifier = cleanEmail.ifBlank { cleanPhone }

        val updates = mutableMapOf<String, Any>(
            "fullName" to cleanName,
            "city" to city.trim(),
            "state" to state.trim(),
            "address" to address.trim(),
            "bio" to bio.trim(),
            "updatedAt" to System.currentTimeMillis()
        )
        if (cleanEmail.isNotBlank()) {
            updates["email"] = cleanEmail
        }
        if (cleanPhone.isNotBlank()) {
            updates["phoneNumber"] = cleanPhone
        }
        if (effectiveIdentifier.isNotBlank()) {
            updates["phoneOrEmail"] = effectiveIdentifier
        }
        if (photoUrl.isNotBlank()) {
            updates["photoUrl"] = photoUrl.trim()
        }

        usersCollection.document(cleanUid).update(updates).await()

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

    /**
     * Soft-deactivates own account per user request while retaining historical data for legal,
     * fraud prevention, and audit reasons.
     * - Validates that no active rentals/escrow bookings exist.
     * - Unpublishes / disables user's rental item listings.
     * - Transitions user document in Firestore to status = "INACTIVE".
     * - Records tamper-proof audit trail in adminAuditLogs.
     * - Signs user out of current session.
     */
    suspend fun deleteOwnAccount(
        currentUser: UserProfile,
        reason: String = "Self-deactivation requested by user from Account Settings"
    ): Result<Unit> = runCatching {
        require(currentUser.role != UserRole.SUPER_ADMIN && currentUser.adminLevel != "MASTER_ROOT") {
            "Master Super Admin account cannot be deleted or deactivated from personal settings. Use Root Master console."
        }

        val cleanUid = currentUser.uid.trim()
        require(cleanUid.isNotBlank()) { "Invalid user account identifier." }

        // Check for active bookings as taker
        val activeTakerBookings = bookingsCollection
            .whereEqualTo("takerId", cleanUid)
            .whereIn("status", listOf("ACTIVE_IN_USE", "APPROVED_AWAITING_PICKUP", "DISPUTED", "RETURN_INSPECTION_PENDING"))
            .get()
            .await()

        if (!activeTakerBookings.isEmpty) {
            throw IllegalStateException("Cannot deactivate account: You have ${activeTakerBookings.size()} active rental booking(s). Please complete or return your rentals first.")
        }

        // Check for active bookings as owner
        val activeOwnerBookings = bookingsCollection
            .whereEqualTo("ownerId", cleanUid)
            .whereIn("status", listOf("ACTIVE_IN_USE", "APPROVED_AWAITING_PICKUP", "DISPUTED", "RETURN_INSPECTION_PENDING"))
            .get()
            .await()

        if (!activeOwnerBookings.isEmpty) {
            throw IllegalStateException("Cannot deactivate account: You have ${activeOwnerBookings.size()} active booking(s) for your listed items. Please resolve or complete them first.")
        }

        // Deactivate user's active item listings so they cannot be rented, while preserving item history
        try {
            val userItems = itemsCollection.whereEqualTo("ownerId", cleanUid).get().await()
            for (doc in userItems.documents) {
                doc.reference.update(
                    mapOf(
                        "isAvailable" to false,
                        "moderationStatus" to "UNPUBLISHED",
                        "status" to "INACTIVE",
                        "updatedAt" to System.currentTimeMillis()
                    )
                ).await()
            }
        } catch (e: Exception) {
            Log.w("RentSphereProfile", "Warning deactivating user items: ${e.message}")
        }

        val now = System.currentTimeMillis()

        // Transition user status to INACTIVE in users collection (data is preserved for security & audit)
        usersCollection.document(cleanUid).update(
            mapOf(
                "status" to "INACTIVE",
                "isBanned" to false,
                "banReason" to "Account deactivated upon user deletion request. Data retained for security, fraud prevention & compliance audit.",
                "deactivatedAt" to now,
                "updatedAt" to now
            )
        ).await()

        // Record audit activity
        recordAdminActivity(
            adminActor = currentUser,
            action = "USER_ACCOUNT_DEACTIVATED",
            targetId = cleanUid,
            targetName = currentUser.fullName,
            targetType = currentUser.role.name,
            details = "User requested account closure. Account transitioned to INACTIVE; records securely retained for safety & audit. Reason: $reason"
        )

        // Sign out user session
        val auth = FirebaseAuth.getInstance()
        auth.signOut()
    }

    suspend fun forceVerifyUserKyc(
        superAdminActor: UserProfile,
        targetUser: UserProfile
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can force-verify KYC."
        }
        usersCollection.document(targetUser.uid).update(
            mapOf(
                "kycVerified" to true,
                "kycStatus" to "VERIFIED",
                "kycRejectionReason" to ""
            )
        ).await()
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "FORCE_VERIFY_KYC",
            targetId = targetUser.uid,
            targetName = targetUser.fullName,
            targetType = "USER",
            details = "Root authority force-verified KYC for ${targetUser.fullName}"
        )
        dispatchNotification(
            recipientEmail = targetUser.phoneOrEmail,
            subject = "RentSphere KYC Verified by Master Root",
            body = "Your identity verification has been confirmed directly by Super Super Admin. Your account now carries the Verified Shield badge.",
            eventType = "APPROVED"
        )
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
        val updates = mapOf(
            "title" to title.trim(),
            "category" to category.trim(),
            "description" to description.trim(),
            "dailyRateInr" to dailyRate,
            "securityDepositInr" to securityDeposit,
            "maxSupportedScope" to maxSupportedScope.name,
            "city" to city.trim()
        )
        itemsCollection.document(itemId).update(updates).await()
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "ROOT_EDIT_ITEM",
            targetId = itemId,
            targetName = title,
            targetType = "ITEM",
            details = "Super Super Admin edited asset: \"$title\", Rate=₹$dailyRate, Deposit=₹$securityDeposit, Scope=${maxSupportedScope.title}"
        )
    }

    suspend fun overrideBookingStatusSuperAdmin(
        superAdminActor: UserProfile,
        booking: BookingRequest,
        newStatus: BookingStatus,
        notes: String = ""
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can execute root booking state overrides."
        }
        val updates = mutableMapOf<String, Any>(
            "status" to newStatus.name
        )
        if (notes.isNotBlank()) {
            updates["earlyReturnNotes"] = "Root Override: $notes"
        }
        bookingsCollection.document(booking.id).update(updates).await()
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "ROOT_OVERRIDE_BOOKING",
            targetId = booking.id,
            targetName = booking.itemTitle,
            targetType = "BOOKING",
            details = "Overrode status from ${booking.status.name} to ${newStatus.name}. Notes: $notes"
        )
        dispatchNotification(
            recipientEmail = booking.takerEmail,
            subject = "Rental Order Status Updated: ${booking.itemTitle}",
            body = "Super Super Admin has updated the order status of your rental for \"${booking.itemTitle}\" to ${newStatus.displayTitle}. $notes",
            eventType = "BOOKING_UPDATE"
        )
        val ownerEmail = resolveOwnerEmail(booking)
        if (ownerEmail.isNotBlank()) {
            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "Rental Order Status Updated: ${booking.itemTitle}",
                body = "Super Super Admin has updated the order status of your asset \"${booking.itemTitle}\" to ${newStatus.displayTitle}. $notes",
                eventType = "BOOKING_UPDATE"
            )
        }
    }

    suspend fun deleteBookingSuperAdmin(
        superAdminActor: UserProfile,
        bookingId: String,
        itemTitle: String
    ): Result<Unit> = runCatching {
        require(superAdminActor.role == UserRole.SUPER_ADMIN) {
            "Unauthorized: Only Super Super Admin can delete bookings."
        }
        bookingsCollection.document(bookingId).delete().await()
        recordAdminActivity(
            adminActor = superAdminActor,
            action = "DELETE_BOOKING",
            targetId = bookingId,
            targetName = itemTitle,
            targetType = "BOOKING",
            details = "Root authority deleted booking record $bookingId for \"$itemTitle\""
        )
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
    // BOOKING LIFECYCLE & IN-APP NOTIFICATIONS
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
        paymentMethod: String = if (scope == GeoScope.HYPER_LOCAL) "CASH_ON_DELIVERY" else "ONLINE_ESCROW"
    ): Result<BookingRequest> = runCatching {
        val agreedMs = if (durationMode == "FIXED_DATE_TIME" && requestedEndTimestamp > requestedStartTimestamp) {
            requestedEndTimestamp - requestedStartTimestamp
        } else {
            numberOfPeriods * 24L * 3600L * 1000L
        }

        val baseRentalPaise = if (durationMode == "FIXED_DATE_TIME") {
            val hours = maxOf(1L, agreedMs / (3600L * 1000L))
            (hours * item.dailyRateInr * 100L) / 24L
        } else {
            numberOfPeriods * item.dailyRateInr * 100L
        }

        val discountPaise = if (durationMode == "TWENTY_FOUR_HOUR_PERIODS" && numberOfPeriods >= 14) {
            (baseRentalPaise * 10L) / 100L
        } else if (durationMode == "TWENTY_FOUR_HOUR_PERIODS" && numberOfPeriods >= 7) {
            (baseRentalPaise * 5L) / 100L
        } else {
            0L
        }

        val rentalChargePaise = baseRentalPaise - discountPaise
        val securityDepositPaise = item.securityDepositInr * 100L
        val deliveryFeePaise = scope.logisticsFeeInr * 100L
        val taxPaise = (rentalChargePaise * 18L) / 100L
        val platformCommissionPaise = ((rentalChargePaise + deliveryFeePaise) * 10L) / 100L // Excludes security deposit!
        val totalAmountPaise = rentalChargePaise + securityDepositPaise + deliveryFeePaise + taxPaise

        val pricingSnapshot = BookingPricingSnapshot(
            rentalDurationMode = durationMode,
            agreedDurationMs = agreedMs,
            numberOfPeriods = numberOfPeriods,
            rentalChargePaise = rentalChargePaise,
            securityDepositPaise = securityDepositPaise,
            deliveryFeePaise = deliveryFeePaise,
            taxPaise = taxPaise,
            discountPaise = discountPaise,
            totalAmountPaise = totalAmountPaise,
            platformCommissionPaise = platformCommissionPaise
        )

        val subtotal = (rentalChargePaise / 100L).toInt()
        val damageShield = (subtotal * 0.05).toInt()
        val docRef = bookingsCollection.document()

        val trackingNum = if (deliveryPartner != null) {
            "${deliveryPartner.trackingPrefix}-${Random.nextInt(100000, 999999)}"
        } else null

        var ownerEmail = item.ownerEmail.trim().lowercase()
        if (ownerEmail.isBlank() && item.ownerId.isNotBlank()) {
            ownerEmail = runCatching {
                usersCollection.document(item.ownerId).get().await().getString("phoneOrEmail")?.trim()?.lowercase() ?: ""
            }.getOrDefault("")
        }

        val challengeToken = UUID.randomUUID().toString()

        val request = BookingRequest(
            id = docRef.id,
            itemId = item.id,
            itemTitle = item.title,
            takerId = taker.uid,
            takerName = taker.fullName.ifBlank { taker.phoneOrEmail },
            takerEmail = taker.phoneOrEmail.trim().lowercase(),
            ownerId = item.ownerId,
            ownerEmail = ownerEmail,
            selectedScope = scope,
            durationDays = numberOfPeriods,
            startDateDelayDays = delayStartDays,
            deliveryPartner = deliveryPartner,
            trackingNumber = trackingNum,
            rentalSubtotalInr = subtotal,
            damageShieldInr = damageShield,
            logisticsFeeInr = scope.logisticsFeeInr,
            refundableDepositInr = item.securityDepositInr,
            status = BookingStatus.PENDING_APPROVAL,
            durationMode = durationMode,
            numberOfPeriods = numberOfPeriods,
            requestedStartTimestamp = requestedStartTimestamp,
            requestedEndTimestamp = requestedEndTimestamp,
            agreedDurationMs = agreedMs,
            pricingSnapshot = pricingSnapshot,
            returnMethod = returnMethod,
            paymentMethod = paymentMethod,
            handoverChallengeToken = challengeToken
        )
        docRef.set(request).await()

        val delayNote = if (delayStartDays > 0) " (Delayed Start: +$delayStartDays days)" else ""
        val logisticsNote = if (deliveryPartner != null) " via ${deliveryPartner.displayName} (Tracking: $trackingNum)" else ""
        val paymentMethodNotice = if (request.isCashOnDelivery) {
            "- Payment Method: 💵 Cash on Delivery (Pay ₹${request.grandTotalInr} to host upon handover & OTP verification)"
        } else {
            "- Payment Method: 🛡️ RentSphere Escrow Protection (₹${request.grandTotalInr} held in escrow)"
        }

        // 1. In-App Notification to Borrower (Taker)
        val borrowerMessage = """
            Hello ${request.takerName},

            Your booking request for "${request.itemTitle}" has been received!
            
            - Duration: $durationDays Days$delayNote
            - Geographic Scope: ${scope.title}$logisticsNote
            - Rental Subtotal: ₹$subtotal
            - 5% Escrow Damage Shield: ₹$damageShield
            - 100% Refundable Security Deposit: ₹${item.securityDepositInr}
            - Grand Total: ₹${request.grandTotalInr}
            $paymentMethodNotice

            Once the owner approves your reservation, you will receive your 4-Digit Pickup Handover OTP.
            
            Thank you for using RentSphere!
        """.trimIndent()

        dispatchNotification(
            recipientEmail = taker.phoneOrEmail,
            subject = "Booking Confirmed: ${request.itemTitle} [Ref #${request.id.take(6)}]",
            body = borrowerMessage,
            eventType = "BOOKED"
        )

        // 2. In-App Notification to Renter (Owner)
        if (ownerEmail.isNotBlank()) {
            val ownerPaymentNotice = if (request.isCashOnDelivery) {
                "- Payment: 💵 Cash on Delivery (Collect ₹${request.grandTotalInr} from borrower in cash/UPI at handover before entering OTP)"
            } else {
                "- Total Booking Value: ₹${request.grandTotalInr} (Escrow Secured)"
            }

            val ownerMessage = """
                Hello ${item.ownerName.ifBlank { "Owner" }},

                You have received a new booking request for your rental item "${request.itemTitle}"!
                
                - Borrower: ${request.takerName} (${request.takerEmail})
                - Duration: $durationDays Days$delayNote
                - Scope: ${scope.title}$logisticsNote
                $ownerPaymentNotice
                
                Please review and approve or decline the reservation in your Renter Studio.
            """.trimIndent()

            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "New Booking Request: ${request.itemTitle} by ${request.takerName}",
                body = ownerMessage,
                eventType = "BOOKED"
            )
        }

        request
    }

    suspend fun approveBooking(booking: BookingRequest): Result<Unit> = runCatching {
        bookingsCollection.document(booking.id)
            .update("status", BookingStatus.APPROVED_AWAITING_PICKUP.name)
            .await()

        val borrowerPaymentNotice = if (booking.isCashOnDelivery) {
            "💵 Cash on Delivery: Please pay ₹${booking.grandTotalInr} in cash or UPI to the host upon pickup handover when sharing your OTP."
        } else {
            "RentSphere Escrow Protection is active."
        }

        // 1. In-App Notification to Borrower (Taker)
        val borrowerMessage = """
            Great news ${booking.takerName}!

            Your rental booking for "${booking.itemTitle}" has been APPROVED by the owner!
            
            🔒 Your 4-Digit Pickup Handover OTP: ${booking.pickupOtp}
            
            Please provide this OTP to the owner or delivery partner during package handover to verify and start your rental.
            
            Geographic Scope: ${booking.selectedScope.title}
            Total Deposit: ₹${booking.refundableDepositInr}
            
            $borrowerPaymentNotice
        """.trimIndent()

        dispatchNotification(
            recipientEmail = booking.takerEmail,
            subject = "Booking Approved! Your Handover OTP: ${booking.pickupOtp}",
            body = borrowerMessage,
            eventType = "APPROVED"
        )

        // 2. In-App Notification to Renter (Owner)
        val ownerEmail = resolveOwnerEmail(booking)
        if (ownerEmail.isNotBlank()) {
            val ownerPaymentNotice = if (booking.isCashOnDelivery) {
                "- Payment: 💵 Cash on Delivery (Collect ₹${booking.grandTotalInr} from borrower before entering their 4-digit OTP)"
            } else {
                "- Security Deposit in Escrow: ₹${booking.refundableDepositInr}"
            }

            val ownerMessage = """
                You approved the booking for "${booking.itemTitle}" by ${booking.takerName}.
                
                - Pickup Handover OTP: Required from borrower at handover
                $ownerPaymentNotice
                
                When meeting for handover (or shipping), ask the borrower for their 4-digit Pickup Handover OTP and verify it in your Renter Studio to activate the rental.
            """.trimIndent()

            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "Booking Approved: ${booking.itemTitle} (Awaiting Handover)",
                body = ownerMessage,
                eventType = "APPROVED"
            )
        }
    }

    suspend fun declineBooking(booking: BookingRequest, reason: String): Result<Unit> = runCatching {
        val cleanReason = reason.trim().ifBlank { "Owner unavailable for requested dates" }
        bookingsCollection.document(booking.id)
            .update(
                mapOf(
                    "status" to BookingStatus.DECLINED.name,
                    "declineReason" to cleanReason
                )
            )
            .await()

        // 1. In-App Notification to Borrower (Taker)
        val borrowerMessage = """
            Hello ${booking.takerName},

            Your booking request for "${booking.itemTitle}" could not be accommodated by the owner at this time.
            
            Reason: $cleanReason
            
            💰 100% Escrow Hold Released: ₹${booking.grandTotalInr} has been refunded back to your original payment method.
            
            Browse other available items in ${booking.selectedScope.title} on RentSphere!
        """.trimIndent()

        dispatchNotification(
            recipientEmail = booking.takerEmail,
            subject = "Booking Update: Request Declined for ${booking.itemTitle}",
            body = borrowerMessage,
            eventType = "REJECTED"
        )

        // 2. In-App Notification to Renter (Owner)
        val ownerEmail = resolveOwnerEmail(booking)
        if (ownerEmail.isNotBlank()) {
            val ownerMessage = """
                You have declined the booking request for "${booking.itemTitle}" by ${booking.takerName}.
                
                Reason provided: $cleanReason
                Escrow hold of ₹${booking.grandTotalInr} has been refunded back to the borrower.
            """.trimIndent()

            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "Booking Declined: ${booking.itemTitle}",
                body = ownerMessage,
                eventType = "REJECTED"
            )
        }
    }

    suspend fun verifyHandoverOtp(booking: BookingRequest, enteredOtp: String): Result<Boolean> =
        runCatching {
            val trimmed = enteredOtp.trim()
            val ownerEmail = resolveOwnerEmail(booking)
            when (booking.status) {
                BookingStatus.APPROVED_AWAITING_PICKUP -> {
                    if (trimmed == booking.pickupOtp) {
                        val startNow = System.currentTimeMillis()
                        val endNow = startNow + (booking.totalEffectiveDays * 24L * 3600L * 1000L)
                        bookingsCollection.document(booking.id)
                            .update(
                                mapOf(
                                    "status" to BookingStatus.ACTIVE_IN_USE.name,
                                    "rentalStartTimestamp" to startNow,
                                    "rentalEndTimestamp" to endNow
                                )
                            )
                            .await()

                        // 1. In-App Notification to Borrower (Taker)
                        val borrowerMessage = """
                            Hello ${booking.takerName},

                            Handover OTP successfully verified! "${booking.itemTitle}" is now marked as DELIVERED & ACTIVE IN USE.
                            
                            - Rental Duration: ${booking.totalEffectiveDays} Days
                            - 4-Digit Return Handover OTP: ${booking.returnOtp}
                            
                            Please retain the return OTP. Upon return, the owner will input this OTP to release your 100% refundable security deposit of ₹${booking.refundableDepositInr}.
                            
                            Happy Renting!
                        """.trimIndent()

                        dispatchNotification(
                            recipientEmail = booking.takerEmail,
                            subject = "Item Delivered! Rental Active for ${booking.itemTitle}",
                            body = borrowerMessage,
                            eventType = "DELIVERED"
                        )

                        // 2. In-App Notification to Renter (Owner)
                        if (ownerEmail.isNotBlank()) {
                            val ownerMessage = """
                                Pickup handover confirmed! "${booking.itemTitle}" has been safely handed over to ${booking.takerName}.
                                
                                - Rental Duration: ${booking.totalEffectiveDays} Days
                                - Status: Active In Use
                                
                                When the borrower returns the asset, verify their Return OTP in Renter Studio to conclude the rental.
                            """.trimIndent()

                            dispatchNotification(
                                recipientEmail = ownerEmail,
                                subject = "Handover Confirmed: ${booking.itemTitle} is Now Active",
                                body = ownerMessage,
                                eventType = "DELIVERED"
                            )
                        }

                        true
                    } else false
                }
                BookingStatus.ACTIVE_IN_USE -> {
                    if (trimmed == booking.returnOtp) {
                        bookingsCollection.document(booking.id)
                            .update("status", BookingStatus.COMPLETED_RETURNED.name)
                            .await()

                        // 1. In-App Notification to Borrower (Taker)
                        val borrowerMessage = """
                            Hello ${booking.takerName},

                            Return OTP verified! The rental for "${booking.itemTitle}" is marked as COMPLETED.
                            
                            Your refundable security deposit of ₹${booking.refundableDepositInr} has been released from Escrow back to your account.
                            
                            Please consider leaving a review and rating for the asset!
                        """.trimIndent()

                        dispatchNotification(
                            recipientEmail = booking.takerEmail,
                            subject = "Rental Completed: Deposit of ₹${booking.refundableDepositInr} Released",
                            body = borrowerMessage,
                            eventType = "DELIVERED"
                        )

                        // 2. In-App Notification to Renter (Owner)
                        if (ownerEmail.isNotBlank()) {
                            val ownerMessage = """
                                Return verified! "${booking.itemTitle}" has been safely returned by ${booking.takerName}.
                                
                                - Rental Status: COMPLETED
                                - Escrow Deposit: Released to borrower
                                - Rental Earnings: Credited to owner
                                
                                The item is now back in your inventory and ready for new rentals.
                            """.trimIndent()

                            dispatchNotification(
                                recipientEmail = ownerEmail,
                                subject = "Item Returned & Rental Completed: ${booking.itemTitle}",
                                body = ownerMessage,
                                eventType = "DELIVERED"
                            )
                        }

                        true
                    } else false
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
        dailyRate: Int
    ): Result<Unit> = runCatching {
        val extraSubtotal = dailyRate * extraDays
        val newEndTimestamp = booking.computedEndTimestamp + (extraDays * 24L * 3600L * 1000L)
        bookingsCollection.document(booking.id).update(
            mapOf(
                "extendedDays" to booking.extendedDays + extraDays,
                "rentalSubtotalInr" to booking.rentalSubtotalInr + extraSubtotal,
                "rentalEndTimestamp" to newEndTimestamp
            )
        ).await()

        dispatchNotification(
            recipientEmail = booking.takerEmail,
            subject = "Rental Duration Extended: +$extraDays Days",
            body = "Your rental duration for \"${booking.itemTitle}\" has been extended by $extraDays days (additional ₹$extraSubtotal). Enjoy your extra time!",
            eventType = "DELIVERED"
        )

        val ownerEmail = resolveOwnerEmail(booking)
        if (ownerEmail.isNotBlank()) {
            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "Rental Extended: ${booking.itemTitle} (+${extraDays} Days)",
                body = "Borrower ${booking.takerName} extended the rental for \"${booking.itemTitle}\" by $extraDays days (additional ₹$extraSubtotal).",
                eventType = "DELIVERED"
            )
        }
    }

    suspend fun assignReturnDeliveryPartner(
        bookingId: String,
        partner: DeliveryPartner
    ): Result<String> = runCatching {
        val trackingNum = "${partner.trackingPrefix}-RET-${Random.nextInt(100000, 999999)}"
        bookingsCollection.document(bookingId).update(
            mapOf(
                "returnDeliveryPartner" to partner.name,
                "returnTrackingNumber" to trackingNum
            )
        ).await()
        trackingNum
    }

    // ==========================================
    // EARLY RETURN & RECENT IMAGE VERIFICATION
    // ==========================================

    suspend fun requestEarlyReturn(
        booking: BookingRequest,
        notes: String,
        proofImageUrl: String?
    ): Result<Unit> = runCatching {
        val updates = mutableMapOf<String, Any?>(
            "isEarlyReturnRequested" to true,
            "earlyReturnNotes" to notes.trim()
        )
        if (!proofImageUrl.isNullOrBlank()) {
            updates["returnProofImageUrl"] = proofImageUrl.trim()
        }
        bookingsCollection.document(booking.id).update(updates).await()

        val borrowerMessage = """
            Hello ${booking.takerName},

            Early return request initiated for "${booking.itemTitle}"!
            
            🔒 Your 4-Digit Return Handover OTP: ${booking.returnOtp}
            
            Please meet the owner or courier for return handover. Once the owner verifies your return OTP, your 100% refundable security deposit of ₹${booking.refundableDepositInr} will be released from Escrow immediately.
            
            ${if (notes.isNotBlank()) "Return notes: $notes\n" else ""}
            ${if (!proofImageUrl.isNullOrBlank()) "Condition photo attached: $proofImageUrl\n" else ""}
            
            Thank you for renting with RentSphere!
        """.trimIndent()

        dispatchNotification(
            recipientEmail = booking.takerEmail,
            subject = "Early Return Initiated: Ready with Return OTP ${booking.returnOtp}",
            body = borrowerMessage,
            eventType = "DELIVERED"
        )

        val ownerEmail = resolveOwnerEmail(booking)
        if (ownerEmail.isNotBlank()) {
            val ownerMessage = """
                Borrower ${booking.takerName} has requested an early return for "${booking.itemTitle}".
                
                ${if (notes.isNotBlank()) "Return notes: $notes\n" else ""}
                ${if (!proofImageUrl.isNullOrBlank()) "Condition photo: $proofImageUrl\n" else ""}
                Please coordinate with the borrower, verify their Return OTP upon receiving the item, and conclude the rental in Renter Studio.
            """.trimIndent()

            dispatchNotification(
                recipientEmail = ownerEmail,
                subject = "Early Return Requested: ${booking.itemTitle} by ${booking.takerName}",
                body = ownerMessage,
                eventType = "DELIVERED"
            )
        }
    }

    suspend fun requestRecentItemPhoto(booking: BookingRequest): Result<Unit> = runCatching {
        bookingsCollection.document(booking.id).update("isRecentPhotoRequested", true).await()

        val ownerEmail = resolveOwnerEmail(booking)
        dispatchNotification(
            recipientEmail = ownerEmail.ifBlank { booking.takerEmail },
            subject = "Photo Request: Borrower requested recent photo for ${booking.itemTitle}",
            body = "The borrower (${booking.takerName}) has requested a fresh, recent photograph of \"${booking.itemTitle}\" to verify current physical condition before handover.",
            eventType = "BOOKED"
        )
    }

    suspend fun uploadRecentItemPhoto(
        itemId: String,
        bookingId: String?,
        imageUrl: String
    ): Result<Unit> = runCatching {
        val cleanUrl = imageUrl.trim()
        val now = System.currentTimeMillis()

        itemsCollection.document(itemId).update(
            mapOf(
                "recentConditionImageUrl" to cleanUrl,
                "recentConditionTimestamp" to now
            )
        ).await()

        if (!bookingId.isNullOrBlank()) {
            bookingsCollection.document(bookingId).update(
                mapOf(
                    "recentConditionImageUrl" to cleanUrl,
                    "isRecentPhotoRequested" to false
                )
            ).await()
        }
    }

    // ==========================================
    // REVIEWS & RATINGS
    // ==========================================

    suspend fun submitReview(
        itemId: String,
        author: UserProfile,
        rating: Int,
        comment: String
    ): Result<Unit> = runCatching {
        val reviewDoc = reviewsCollection.document()
        val review = ItemReview(
            id = reviewDoc.id,
            itemId = itemId,
            authorId = author.uid,
            authorName = author.fullName.ifBlank { author.phoneOrEmail },
            rating = rating.coerceIn(1, 5),
            comment = comment.trim(),
            timestamp = System.currentTimeMillis()
        )
        reviewDoc.set(review).await()

        // Update item average rating
        val existingReviews = reviewsCollection.whereEqualTo("itemId", itemId).get().await()
        val allRatings = existingReviews.documents.mapNotNull { it.getLong("rating")?.toInt() } + rating
        val newAvg = (allRatings.sum().toDouble() / allRatings.size).let {
            Math.round(it * 10.0) / 10.0
        }
        itemsCollection.document(itemId).update(
            mapOf(
                "rating" to newAvg,
                "reviewCount" to allRatings.size
            )
        ).await()
    }

    // ==========================================
    // HELP & SUPPORT TICKETS
    // ==========================================

    suspend fun submitSupportTicket(
        author: UserProfile,
        category: String,
        subject: String,
        message: String
    ): Result<Unit> = runCatching {
        val doc = ticketsCollection.document()
        val ticket = SupportTicket(
            id = doc.id,
            authorId = author.uid,
            authorName = author.fullName.ifBlank { author.phoneOrEmail },
            authorRole = author.role,
            category = category,
            subject = subject.trim(),
            message = message.trim(),
            status = "OPEN",
            timestamp = System.currentTimeMillis()
        )
        doc.set(ticket).await()
    }

    // ==========================================
    // FIREBASE STORAGE IMAGE UPLOAD & OPTIMIZATION
    // ==========================================

    suspend fun uploadImage(uri: Uri, folder: String = "general"): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()

            // 1. Compress image to clean, high-performance JPEG bytes (~60-100KB)
            val imageBytes: ByteArray = if (appContext != null) {
                runCatching { compressImage(appContext, uri) }.getOrNull()
                    ?: appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Could not read image from device")
            } else {
                throw IllegalStateException("Application context unavailable for image upload")
            }

            val fileName = "$folder/${UUID.randomUUID()}_${System.currentTimeMillis()}.jpg"
            val metadata = StorageMetadata.Builder()
                .setContentType("image/jpeg")
                .setCustomMetadata("uploadedAt", System.currentTimeMillis().toString())
                .build()

            // 2. Upload directly to confirmed bucket gs://rentsphere-9a9a2.firebasestorage.app
            val primaryAttempt = runCatching {
                val ref = storage.reference.child(fileName)
                ref.putBytes(imageBytes, metadata).await()
                val downloadUrl = ref.downloadUrl.await().toString()
                Log.d("RentalRepository", "Successfully uploaded image to $fileName: $downloadUrl")
                downloadUrl
            }
            if (primaryAttempt.isSuccess && primaryAttempt.getOrThrow().isNotBlank()) {
                return@withContext primaryAttempt.getOrThrow()
            }

            Log.w("RentalRepository", "Primary storage attempt failed: ${primaryAttempt.exceptionOrNull()?.message}, checking fallbacks")

            // 3. Try alternative standard Firebase Storage bucket formats
            val candidateBuckets = listOf(
                "gs://rentsphere-9a9a2.firebasestorage.app",
                "rentsphere-9a9a2.firebasestorage.app",
                "gs://rentsphere-9a9a2.appspot.com"
            )
            for (bucket in candidateBuckets) {
                val altAttempt = runCatching {
                    val altStorage = FirebaseStorage.getInstance(bucket)
                    val ref = altStorage.reference.child(fileName)
                    ref.putBytes(imageBytes, metadata).await()
                    val downloadUrl = ref.downloadUrl.await().toString()
                    Log.d("RentalRepository", "Successfully uploaded via bucket $bucket: $downloadUrl")
                    downloadUrl
                }
                if (altAttempt.isSuccess && altAttempt.getOrThrow().isNotBlank()) {
                    return@withContext altAttempt.getOrThrow()
                }
            }

            // 4. Resilient Fallback: Encode compressed image to standard Data URI
            // Coil 3 natively decodes data:image/jpeg;base64,... and Firestore documents support up to 1MB.
            // This ensures image uploads succeed 100% reliably even if Cloud Storage rules are restricted.
            val base64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            Log.d("RentalRepository", "Using safe Base64 data URI fallback for image (${imageBytes.size} bytes)")
            "data:image/jpeg;base64,$base64"
        }
    }

    private fun compressImage(context: Context, uri: Uri, maxDimension: Int = 1080): ByteArray {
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
        val scaled = if (decoded.width > maxDimension || decoded.height > maxDimension) {
            val ratio = minOf(maxDimension.toFloat() / decoded.width, maxDimension.toFloat() / decoded.height)
            val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
            val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        } else {
            decoded
        }

        // Apply rotation if needed
        val finalBitmap = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
        } else {
            scaled
        }

        val out = ByteArrayOutputStream()
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return out.toByteArray()
    }

    suspend fun submitUserKyc(
        uid: String,
        userEmail: String,
        userName: String,
        documentType: String,
        documentNumber: String,
        documentImageUrl: String
    ): Result<Unit> = runCatching {
        usersCollection.document(uid).set(
            mapOf(
                "kycStatus" to "PENDING",
                "kycDocumentType" to documentType.trim(),
                "kycDocumentNumber" to documentNumber.trim(),
                "kycDocumentImageUrl" to documentImageUrl.trim(),
                "kycSubmittedTimestamp" to System.currentTimeMillis(),
                "kycRejectionReason" to "",
                "isKycVerified" to false,
                "kycVerified" to false
            ),
            SetOptions.merge()
        ).await()

        dispatchNotification(
            recipientEmail = userEmail,
            subject = "KYC Verification Documents Received",
            body = """
                Hello $userName,

                Your KYC verification documents have been safely received by RentSphere Governance.
                
                - Document Type: $documentType
                - Document ID: ${documentNumber.take(4)}****
                
                Our administrative compliance team will review your application shortly. Once verified, your account will receive full platform credentials.
                
                Thank you for keeping RentSphere safe!
            """.trimIndent(),
            eventType = "BOOKED"
        )
    }

    suspend fun approveUserKyc(user: UserProfile, actor: UserProfile? = null): Result<Unit> = runCatching {
        usersCollection.document(user.uid).set(
            mapOf(
                "isKycVerified" to true,
                "kycVerified" to true,
                "kycStatus" to "VERIFIED",
                "kycRejectionReason" to ""
            ),
            SetOptions.merge()
        ).await()

        actor?.let {
            recordAdminActivity(it, "APPROVE_KYC", user.uid, user.fullName, "USER", "Approved KYC verification")
        }

        dispatchNotification(
            recipientEmail = user.phoneOrEmail,
            subject = "🎉 Congratulations! Your RentSphere KYC is Approved",
            body = """
                Hello ${user.fullName},

                Your identity verification (KYC) has been reviewed and APPROVED by Platform Administration!
                
                Your profile now carries the Verified Shield badge. You enjoy full access to escrow bookings, higher asset tiers, and seamless renting.
                
                Happy Renting,
                RentSphere Compliance Team
            """.trimIndent(),
            eventType = "APPROVED"
        )
    }

    suspend fun rejectUserKyc(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> = runCatching {
        val cleanReason = reason.trim().ifBlank { "Document unreadable or credentials mismatch." }
        usersCollection.document(user.uid).set(
            mapOf(
                "isKycVerified" to false,
                "kycVerified" to false,
                "kycStatus" to "REJECTED",
                "kycRejectionReason" to cleanReason
            ),
            SetOptions.merge()
        ).await()

        actor?.let {
            recordAdminActivity(it, "DECLINE_KYC", user.uid, user.fullName, "USER", "Declined KYC. Reason: $cleanReason")
        }

        dispatchNotification(
            recipientEmail = user.phoneOrEmail,
            subject = "KYC Verification Update: Action Required",
            body = """
                Hello ${user.fullName},

                Your recent KYC submission could not be verified by Platform Administration.
                
                Reason: $cleanReason
                
                Please open RentSphere App Settings and resubmit with a clear photograph of your government-issued ID.
                
                RentSphere Compliance Team
            """.trimIndent(),
            eventType = "REJECTED"
        )
    }

    suspend fun requestUserReKyc(user: UserProfile, reason: String, actor: UserProfile? = null): Result<Unit> = runCatching {
        val cleanReason = reason.trim().ifBlank { "Periodic compliance re-verification requested by administrator." }
        usersCollection.document(user.uid).set(
            mapOf(
                "isKycVerified" to false,
                "kycVerified" to false,
                "kycStatus" to "RE_KYC_REQUIRED",
                "kycRejectionReason" to cleanReason
            ),
            SetOptions.merge()
        ).await()

        actor?.let {
            recordAdminActivity(it, "RE_KYC_REQUEST", user.uid, user.fullName, "USER", "Requested Re-KYC. Reason: $cleanReason")
        }

        dispatchNotification(
            recipientEmail = user.phoneOrEmail,
            subject = "Action Required: RentSphere Re-KYC Verification",
            body = """
                Hello ${user.fullName},

                Platform Administration has requested a Re-KYC (Identity Re-Verification) for your RentSphere account.
                
                Reason: $cleanReason
                
                Please open RentSphere App Settings -> KYC Identity Verification to upload your updated government-issued identity proof.
                
                RentSphere Compliance Team
            """.trimIndent(),
            eventType = "RE_KYC"
        )
    }

    suspend fun resolveDispute(bookingId: String, refundDepositToTaker: Boolean, actor: UserProfile? = null): Result<Unit> =
        runCatching {
            bookingsCollection.document(bookingId)
                .update(
                    mapOf(
                        "status" to BookingStatus.COMPLETED_RETURNED.name,
                        "depositRefundedToTaker" to refundDepositToTaker
                    )
                )
                .await()
            actor?.let {
                val outcome = if (refundDepositToTaker) "Refunded deposit to Taker" else "Released deposit to Owner"
                recordAdminActivity(it, "RESOLVE_DISPUTE", bookingId, "", "BOOKING", "Arbitrated dispute: $outcome")
            }
        }

    suspend fun dispatchNotification(
        recipientEmail: String,
        subject: String,
        body: String,
        eventType: String
    ) = runCatching {
        if (recipientEmail.isBlank()) return@runCatching
        val doc = notificationsCollection.document()
        val notification = EmailNotification(
            id = doc.id,
            recipientEmail = recipientEmail.trim().lowercase(),
            subject = subject,
            body = body,
            eventType = eventType,
            timestamp = System.currentTimeMillis()
        )
        doc.set(notification).await()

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
        Log.w("RentalRepository", "Could not write in-app notification: ${it.message}")
    }

    private suspend fun dispatchEmail(
        recipientEmail: String,
        subject: String,
        body: String,
        eventType: String
    ) = dispatchNotification(recipientEmail, subject, body, eventType)

    /** Delete a specific in-app notification by document ID */
    suspend fun deleteNotification(notificationId: String): Result<Unit> = runCatching {
        if (notificationId.isNotBlank()) {
            notificationsCollection.document(notificationId).delete().await()
        }
    }

    /** Clear all in-app notifications for a given user email */
    suspend fun clearAllNotifications(userEmail: String): Result<Unit> = runCatching {
        val cleanEmail = userEmail.trim().lowercase()
        if (cleanEmail.isNotBlank()) {
            val snapshot = notificationsCollection
                .whereEqualTo("recipientEmail", cleanEmail)
                .get()
                .await()
            if (!snapshot.isEmpty) {
                val batch = db.batch()
                snapshot.documents.forEach { doc ->
                    batch.delete(doc.reference)
                }
                batch.commit().await()
            }
        }
    }

    // ==========================================
    // RENTAL ENGINE BACKEND CLOUD FUNCTIONS INTEGRATION
    // ==========================================

    suspend fun calculateBookingPrice(
        productId: String,
        mode: String,
        numberOfPeriods: Int = 1,
        requestedStartTimestamp: Long = 0L,
        requestedEndTimestamp: Long = 0L
    ): Result<BookingPricingSnapshot> = runCatching {
        val payload = hashMapOf<String, Any>(
            "productId" to productId,
            "mode" to mode,
            "numberOfPeriods" to numberOfPeriods,
            "requestedStartTimestamp" to requestedStartTimestamp,
            "requestedEndTimestamp" to requestedEndTimestamp
        )
        val result = functions.getHttpsCallable("calculateBookingPrice").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        val data = result.data as? Map<String, Any> ?: emptyMap()
        BookingPricingSnapshot(
            rentalDurationMode = data["rentalDurationMode"] as? String ?: mode,
            agreedDurationMs = (data["agreedDurationMs"] as? Number)?.toLong() ?: 0L,
            numberOfPeriods = (data["numberOfPeriods"] as? Number)?.toInt() ?: numberOfPeriods,
            rentalChargePaise = (data["rentalChargePaise"] as? Number)?.toLong() ?: 0L,
            securityDepositPaise = (data["securityDepositPaise"] as? Number)?.toLong() ?: 0L,
            deliveryFeePaise = (data["deliveryFeePaise"] as? Number)?.toLong() ?: 0L,
            taxPaise = (data["taxPaise"] as? Number)?.toLong() ?: 0L,
            discountPaise = (data["discountPaise"] as? Number)?.toLong() ?: 0L,
            totalAmountPaise = (data["totalAmountPaise"] as? Number)?.toLong() ?: 0L,
            platformCommissionPaise = (data["platformCommissionPaise"] as? Number)?.toLong() ?: 0L
        )
    }

    suspend fun createRentalBookingBackend(
        productId: String,
        mode: String,
        numberOfPeriods: Int = 1,
        requestedStartTimestamp: Long = 0L,
        requestedEndTimestamp: Long = 0L,
        deliveryScope: String = "HYPER_LOCAL",
        returnMethod: String = "VENDOR_PICKUP"
    ): Result<String> = runCatching {
        val payload = hashMapOf<String, Any>(
            "productId" to productId,
            "mode" to mode,
            "numberOfPeriods" to numberOfPeriods,
            "requestedStartTimestamp" to requestedStartTimestamp,
            "requestedEndTimestamp" to requestedEndTimestamp,
            "deliveryScope" to deliveryScope,
            "returnMethod" to returnMethod
        )
        val result = functions.getHttpsCallable("createRentalBooking").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        val data = result.data as? Map<String, Any> ?: emptyMap()
        data["bookingId"] as? String ?: throw IllegalStateException("Booking ID not returned from backend")
    }

    suspend fun generateHandoverChallenge(bookingId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId)
        val result = functions.getHttpsCallable("generateHandoverChallenge").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun scanHandoverQR(bookingId: String, challengeToken: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId, "challengeToken" to challengeToken)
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
        conditionNotes: String,
        accessoriesConfirmed: List<String>,
        handoverProofPhotoUrl: String
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "conditionNotes" to conditionNotes,
            "accessoriesConfirmed" to accessoriesConfirmed,
            "handoverProofPhotoUrl" to handoverProofPhotoUrl
        )
        val result = functions.getHttpsCallable("confirmHandover").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun requestReturnBackend(
        bookingId: String,
        method: String,
        scheduledTime: Long,
        pickupAddress: String = "",
        returnHubId: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "method" to method,
            "scheduledTime" to scheduledTime,
            "pickupAddress" to pickupAddress,
            "returnHubId" to returnHubId
        )
        val result = functions.getHttpsCallable("requestReturn").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun generateReturnChallenge(bookingId: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId)
        val result = functions.getHttpsCallable("generateReturnChallenge").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun scanReturnQR(bookingId: String, challengeToken: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId, "challengeToken" to challengeToken)
        val result = functions.getHttpsCallable("scanReturnQR").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun verifyReturnOtpBackend(bookingId: String, enteredOtp: String): Result<Map<String, Any>> = runCatching {
        val payload = mapOf("bookingId" to bookingId, "enteredOtp" to enteredOtp.trim())
        val result = functions.getHttpsCallable("verifyReturnOTP").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun confirmReturnReceiptBackend(
        bookingId: String,
        returnMethod: String,
        notes: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "returnMethod" to returnMethod,
            "notes" to notes
        )
        val result = functions.getHttpsCallable("confirmReturnReceipt").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun submitReturnInspectionBackend(
        bookingId: String,
        condition: String,
        damageNotes: String,
        evidencePhotoUrls: List<String>,
        claimedDeductionPaise: Long
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "condition" to condition,
            "damageNotes" to damageNotes,
            "evidencePhotoUrls" to evidencePhotoUrls,
            "claimedDeductionPaise" to claimedDeductionPaise
        )
        val result = functions.getHttpsCallable("submitReturnInspection").call(payload).await()
        @Suppress("UNCHECKED_CAST")
        result.data as? Map<String, Any> ?: emptyMap()
    }

    suspend fun processDepositRefundBackend(
        bookingId: String,
        damageDeductionPaise: Long = 0L,
        deductionReason: String = ""
    ): Result<Map<String, Any>> = runCatching {
        val payload = mapOf(
            "bookingId" to bookingId,
            "damageDeductionPaise" to damageDeductionPaise,
            "deductionReason" to deductionReason
        )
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
}
