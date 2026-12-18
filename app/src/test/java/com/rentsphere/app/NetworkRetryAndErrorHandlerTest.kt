package com.rentsphere.app

import com.rentsphere.app.util.NetworkRetryHelper
import com.rentsphere.app.util.RentSphereErrorHandler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class NetworkRetryAndErrorHandlerTest {

    @Test
    fun retriesTransientSlowNetworkErrorsAndSucceeds() = runTest {
        var attempts = 0
        val result = NetworkRetryHelper.executeWithRetry(
            maxAttempts = 3,
            initialDelayMs = 10L
        ) { attempt ->
            attempts = attempt
            if (attempt < 3) {
                throw SocketTimeoutException("Simulated slow network timeout on attempt $attempt")
            }
            "BOOKING_CONFIRMED"
        }

        assertEquals("BOOKING_CONFIRMED", result)
        assertEquals(3, attempts)
    }

    @Test
    fun stopsImmediatelyForNonRetryableAuthorizationAndValidationErrors() = runTest {
        var attempts = 0
        var caught: Throwable? = null
        try {
            NetworkRetryHelper.executeWithRetry(maxAttempts = 3, initialDelayMs = 10L) { attempt ->
                attempts = attempt
                throw SecurityException("Permission denied by backend")
            }
        } catch (err: Throwable) {
            caught = err
        }

        assertEquals(1, attempts)
        assertTrue(caught is SecurityException)
        assertFalse(NetworkRetryHelper.isRetryable(SecurityException("denied")))
        assertFalse(NetworkRetryHelper.isRetryable(IllegalArgumentException("bad input")))
    }

    @Test
    fun offlineExhaustionPropagatesFinalIoExceptionAfterMaxAttempts() = runTest {
        var attempts = 0
        var caught: Throwable? = null
        try {
            NetworkRetryHelper.executeWithRetry(maxAttempts = 3, initialDelayMs = 5L) { attempt ->
                attempts = attempt
                throw IOException("Device is offline (attempt $attempt)")
            }
        } catch (err: Throwable) {
            caught = err
        }

        assertEquals(3, attempts)
        assertTrue(caught is IOException)
        assertTrue(caught.message?.contains("attempt 3") == true)
    }

    @Test
    fun errorHandlerTranslatesExceptionsIntoSafeUserMessages() {
        val secInfo = RentSphereErrorHandler.parseAndLog(
            operationName = "approveListing",
            throwable = SecurityException("Admin claim required"),
            functionName = "approveListing"
        )
        assertEquals("SecurityPolicy", secInfo.errorSource)
        assertEquals("SECURITY_VIOLATION", secInfo.errorCode)
        assertTrue(secInfo.userFriendlyMessage.contains("Admin claim required"))

        val valInfo = RentSphereErrorHandler.parseAndLog(
            operationName = "createRentalBooking",
            throwable = IllegalArgumentException("End date must be after start date"),
            functionName = "createRentalBooking"
        )
        assertEquals("Validation", valInfo.errorSource)
        assertEquals("VALIDATION_FAILED", valInfo.errorCode)
        assertTrue(valInfo.userFriendlyMessage.contains("End date"))

        val notFoundInfo = RentSphereErrorHandler.parseAndLog(
            operationName = "getBookingDetails",
            throwable = RuntimeException("NOT_FOUND"),
            functionName = "getBookingDetails"
        )
        assertTrue(notFoundInfo.userFriendlyMessage.contains("getBookingDetails"))
    }
}
