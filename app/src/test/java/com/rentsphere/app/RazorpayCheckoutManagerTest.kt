package com.rentsphere.app

import com.razorpay.Checkout
import com.rentsphere.app.util.RazorpayCheckoutManager
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RazorpayCheckoutManagerTest {

    @Test
    fun validateRequestRejectsMissingKeyOrderOrNonPositiveAmount() {
        val missingKey = RazorpayCheckoutManager.CheckoutLaunchRequest(
            internalPaymentId = "pay_1",
            keyId = "",
            gatewayOrderId = "order_123",
            amountPaise = 50_000L
        )
        assertNotNull(RazorpayCheckoutManager.validateRequest(missingKey))

        val invalidKeyPrefix = missingKey.copy(keyId = "pk_live_wrong")
        assertNotNull(RazorpayCheckoutManager.validateRequest(invalidKeyPrefix))

        val missingOrder = missingKey.copy(keyId = "rzp_test_123", gatewayOrderId = "")
        assertNotNull(RazorpayCheckoutManager.validateRequest(missingOrder))

        val zeroAmount = missingKey.copy(keyId = "rzp_test_123", amountPaise = 0L)
        assertNotNull(RazorpayCheckoutManager.validateRequest(zeroAmount))

        val valid = missingKey.copy(keyId = "rzp_test_123")
        assertNull(RazorpayCheckoutManager.validateRequest(valid))
    }

    @Test
    fun parseErrorDescriptionHandlesCancellationAndJsonErrorPayloads() {
        val cancelMsg = RazorpayCheckoutManager.parseErrorDescription(Checkout.PAYMENT_CANCELED, "")
        assertTrue(cancelMsg.contains("cancelled", ignoreCase = true))

        val jsonErr = """{"error":{"code":"BAD_REQUEST_ERROR","description":"Payment failed due to insufficient funds"}}"""
        val parsed = RazorpayCheckoutManager.parseErrorDescription(Checkout.NETWORK_ERROR, jsonErr)
        assertTrue(parsed.contains("insufficient funds"))

        val plain = RazorpayCheckoutManager.parseErrorDescription(500, "Gateway timeout")
        assertTrue(plain.contains("Gateway timeout"))
    }
}
