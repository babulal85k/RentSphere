package com.rentsphere.app.util

import android.app.Activity
import android.content.Context
import android.util.Log
import com.razorpay.Checkout
import com.razorpay.PaymentData
import org.json.JSONObject

/**
 * Coordinates the official Razorpay Android Checkout SDK with MainActivity's
 * PaymentResultWithDataListener callbacks.
 *
 * Security invariants:
 * - Never embeds RAZORPAY_KEY_SECRET or RAZORPAY_WEBHOOK_SECRET in the client.
 * - Accepts only server-issued gatewayOrderId, amountPaise, and public keyId (rzp_test_ / rzp_live_).
 * - Never marks a booking or payment successful on client callback alone; callers must pass the
 *   returned (paymentId, orderId, signature) to the backend verifyPayment Cloud Function.
 */
object RazorpayCheckoutManager {
    private const val TAG = "RentSphereRazorpay"

    data class CheckoutLaunchRequest(
        val internalPaymentId: String,
        val keyId: String,
        val gatewayOrderId: String,
        val amountPaise: Long,
        val currency: String = "INR",
        val description: String = "RentSphere Equipment Rental",
        val prefillName: String = "",
        val prefillEmail: String = "",
        val prefillPhone: String = "",
        val preferredMethod: String = "" // "upi", "card", "netbanking", or ""
    )

    data class CheckoutSuccessPayload(
        val internalPaymentId: String,
        val gatewayPaymentId: String,
        val gatewayOrderId: String,
        val gatewaySignature: String
    )

    private var activeInternalPaymentId: String = ""
    private var activeGatewayOrderId: String = ""
    private var activeOnSuccess: ((CheckoutSuccessPayload) -> Unit)? = null
    private var activeOnError: ((code: Int, message: String) -> Unit)? = null

    @Volatile
    private var hasPreloaded: Boolean = false

    fun preload(context: Context) {
        if (hasPreloaded) return
        hasPreloaded = true
        runCatching {
            Checkout.preload(context.applicationContext)
        }.onFailure { err ->
            hasPreloaded = false
            Log.w(TAG, "Razorpay preload skipped: ${err.message}")
        }
    }

    fun validateRequest(request: CheckoutLaunchRequest): String? {
        if (request.internalPaymentId.isBlank()) {
            return "Internal payment ID is missing from backend order response."
        }
        if (!request.keyId.trim().startsWith("rzp_")) {
            return "Razorpay is not configured on the backend yet (missing valid RAZORPAY_KEY_ID)."
        }
        if (request.gatewayOrderId.isBlank()) {
            return "Razorpay order ID is missing from backend order response."
        }
        if (request.amountPaise <= 0L) {
            return "Invalid payment amount (${request.amountPaise} paise)."
        }
        return null
    }

    fun launchCheckout(
        activity: Activity,
        request: CheckoutLaunchRequest,
        onSuccess: (CheckoutSuccessPayload) -> Unit,
        onError: (code: Int, message: String) -> Unit
    ) {
        val validationError = validateRequest(request)
        if (validationError != null) {
            onError(-1, validationError)
            return
        }

        preload(activity.applicationContext)

        activeInternalPaymentId = request.internalPaymentId
        activeGatewayOrderId = request.gatewayOrderId
        activeOnSuccess = onSuccess
        activeOnError = onError

        try {
            val checkout = Checkout()
            checkout.setKeyID(request.keyId.trim())

            val options = JSONObject().apply {
                put("name", "RentSphere")
                put("description", request.description.take(255))
                put("order_id", request.gatewayOrderId.trim())
                put("currency", request.currency.ifBlank { "INR" })
                put("amount", request.amountPaise)
                put("retry", JSONObject().apply {
                    put("enabled", true)
                    put("max_count", 2)
                })
                put("theme", JSONObject().apply {
                    put("color", "#1A56DB")
                })
                val prefill = JSONObject()
                if (request.prefillName.isNotBlank()) prefill.put("name", request.prefillName.trim())
                if (request.prefillEmail.isNotBlank()) prefill.put("email", request.prefillEmail.trim())
                if (request.prefillPhone.isNotBlank()) prefill.put("contact", request.prefillPhone.trim())
                if (prefill.length() > 0) {
                    put("prefill", prefill)
                }
                if (request.preferredMethod.equals("UPI", ignoreCase = true)) {
                    put("method", JSONObject().apply {
                        put("upi", true)
                        put("card", true)
                        put("netbanking", true)
                        put("wallet", true)
                    })
                }
            }

            checkout.open(activity, options)
        } catch (e: Exception) {
            clearCallbacks()
            val msg = e.localizedMessage ?: "Unable to launch Razorpay Checkout."
            Log.e(TAG, "Failed to open Razorpay Checkout: $msg", e)
            onError(-2, msg)
        }
    }

    fun dispatchPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        val callback = activeOnSuccess
        val internalId = activeInternalPaymentId
        val fallbackOrderId = activeGatewayOrderId
        clearCallbacks()

        val payId = paymentData?.paymentId?.takeIf { it.isNotBlank() } ?: razorpayPaymentId.orEmpty()
        val orderId = paymentData?.orderId?.takeIf { it.isNotBlank() } ?: fallbackOrderId
        val signature = paymentData?.signature.orEmpty()

        if (payId.isBlank() || signature.isBlank()) {
            Log.w(TAG, "Razorpay success callback missing paymentId or signature.")
            return
        }

        callback?.invoke(
            CheckoutSuccessPayload(
                internalPaymentId = internalId,
                gatewayPaymentId = payId,
                gatewayOrderId = orderId,
                gatewaySignature = signature
            )
        )
    }

    fun dispatchPaymentError(code: Int, response: String?, paymentData: PaymentData?) {
        val callback = activeOnError
        clearCallbacks()

        val cleanMessage = parseErrorDescription(code, response)
        Log.w(TAG, "Razorpay payment error/cancel (code=$code): $cleanMessage")
        callback?.invoke(code, cleanMessage)
    }

    internal fun parseErrorDescription(code: Int, rawResponse: String?): String {
        if (code == Checkout.PAYMENT_CANCELED) {
            return "Payment was cancelled before completion. Your order is still pending until expiry."
        }
        val raw = rawResponse?.trim().orEmpty()
        if (raw.startsWith("{")) {
            runCatching {
                val json = JSONObject(raw)
                val errObj = json.optJSONObject("error")
                val desc = errObj?.optString("description")?.takeIf { it.isNotBlank() }
                    ?: json.optString("description").takeIf { it.isNotBlank() }
                if (!desc.isNullOrBlank()) return desc
            }
        }
        return raw.ifBlank { "Razorpay payment failed (code $code). Please retry." }
    }

    internal fun clearCallbacks() {
        activeInternalPaymentId = ""
        activeGatewayOrderId = ""
        activeOnSuccess = null
        activeOnError = null
    }
}
