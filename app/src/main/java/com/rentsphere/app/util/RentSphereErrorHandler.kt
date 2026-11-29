package com.rentsphere.app.util

import android.util.Log
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException

/**
 * Structured diagnostic logging and error handling for RentSphere.
 * Translates low-level Firebase and network errors into actionable, human-readable
 * messages while logging detailed diagnostics for developers without exposing credentials.
 */
object RentSphereErrorHandler {

    private const val TAG = "RentSphereDiag"
    private const val PROJECT_ID = "rentsphere-9a9a2"
    private const val FUNCTION_REGION = "us-central1"

    data class ParsedErrorInfo(
        val operationName: String,
        val functionName: String?,
        val targetUid: String?,
        val errorSource: String,
        val errorCode: String,
        val backendMessage: String?,
        val userFriendlyMessage: String
    )

    fun parseAndLog(
        operationName: String,
        throwable: Throwable,
        targetUid: String? = null,
        functionName: String? = null
    ): ParsedErrorInfo {
        val errorSource: String
        val errorCode: String
        val backendMessage: String?
        val userMessage: String

        when (throwable) {
            is FirebaseFunctionsException -> {
                errorSource = "CloudFunctions"
                errorCode = throwable.code.name
                backendMessage = throwable.message

                userMessage = when (throwable.code) {
                    FirebaseFunctionsException.Code.NOT_FOUND -> {
                        val fn = functionName ?: "requested function"
                        "Backend Cloud Function [$fn] is not deployed to Firebase project [$PROJECT_ID] in region [$FUNCTION_REGION]. Please deploy the function via Firebase CLI or contact the platform administrator."
                    }
                    FirebaseFunctionsException.Code.PERMISSION_DENIED -> {
                        val msg = throwable.message?.takeIf { it.isNotBlank() && it != "PERMISSION_DENIED" }
                        msg ?: "Access Denied: Caller does not possess verified Super Admin clearance for [$operationName]."
                    }
                    FirebaseFunctionsException.Code.UNAUTHENTICATED -> {
                        "Session Expired: Authentication required to perform [$operationName]. Please re-login."
                    }
                    FirebaseFunctionsException.Code.FAILED_PRECONDITION -> {
                        throwable.message?.takeIf { it.isNotBlank() && it != "FAILED_PRECONDITION" }
                            ?: "Operation rejected by server safety preconditions for [$operationName]."
                    }
                    FirebaseFunctionsException.Code.ALREADY_EXISTS -> {
                        throwable.message?.takeIf { it.isNotBlank() && it != "ALREADY_EXISTS" }
                            ?: "Account or resource already exists with these credentials."
                    }
                    FirebaseFunctionsException.Code.INVALID_ARGUMENT -> {
                        throwable.message?.takeIf { it.isNotBlank() && it != "INVALID_ARGUMENT" }
                            ?: "Invalid input argument provided for [$operationName]."
                    }
                    FirebaseFunctionsException.Code.UNAVAILABLE -> {
                        "Cloud Functions service is temporarily unavailable. Check your network connection or Firebase service health."
                    }
                    FirebaseFunctionsException.Code.INTERNAL -> {
                        throwable.message?.takeIf { it.isNotBlank() && it != "INTERNAL" }
                            ?: "Internal server error occurred in [$functionName]. Please consult backend logs."
                    }
                    else -> {
                        throwable.message?.takeIf { it.isNotBlank() && it != throwable.code.name }
                            ?: "Cloud Function error in [$functionName]: ${throwable.code.name}"
                    }
                }
            }

            is FirebaseFirestoreException -> {
                errorSource = "CloudFirestore"
                errorCode = throwable.code.name
                backendMessage = throwable.message

                userMessage = when (throwable.code) {
                    FirebaseFirestoreException.Code.NOT_FOUND -> {
                        "Database document not found for target [${targetUid ?: "unknown"}] during [$operationName]."
                    }
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                        "Access Denied: Missing Firestore Security Rule clearance for [$operationName]."
                    }
                    FirebaseFirestoreException.Code.UNAVAILABLE -> {
                        "Firestore database is temporarily unreachable. Please check internet connection."
                    }
                    else -> {
                        throwable.message ?: "Database error during [$operationName]: ${throwable.code.name}"
                    }
                }
            }

            is FirebaseAuthException -> {
                errorSource = "FirebaseAuth"
                errorCode = throwable.errorCode
                backendMessage = throwable.message

                userMessage = when (throwable.errorCode) {
                    "ERROR_USER_NOT_FOUND" -> "Firebase Authentication account not found for target UID [${targetUid ?: "unknown"}]."
                    "ERROR_EMAIL_ALREADY_IN_USE" -> "The specified email address is already registered to another account."
                    "ERROR_WEAK_PASSWORD" -> "The specified password does not meet minimum security requirements."
                    "ERROR_INVALID_EMAIL" -> "The specified email address format is invalid."
                    else -> throwable.localizedMessage ?: "Authentication error: ${throwable.errorCode}"
                }
            }

            is SecurityException -> {
                errorSource = "SecurityPolicy"
                errorCode = "SECURITY_VIOLATION"
                backendMessage = throwable.message
                userMessage = throwable.localizedMessage ?: "Security policy violation: Operation unauthorized."
            }

            is IllegalArgumentException, is IllegalStateException -> {
                errorSource = "Validation"
                errorCode = "VALIDATION_FAILED"
                backendMessage = throwable.message
                userMessage = throwable.localizedMessage ?: "Validation failed for [$operationName]."
            }

            else -> {
                errorSource = throwable.javaClass.simpleName
                errorCode = "UNKNOWN"
                backendMessage = throwable.message
                val rawMsg = throwable.localizedMessage ?: throwable.message ?: "Unknown error"
                userMessage = if (rawMsg.contains("NOT_FOUND", ignoreCase = true)) {
                    "Target resource or backend function [$functionName] was not found."
                } else {
                    rawMsg
                }
            }
        }

        // Structured developer diagnostic log (NO sensitive credentials, tokens, or OTPs)
        Log.e(
            TAG,
            """
            ========== [RentSphere Structured Error Diagnostic] ==========
            Operation:        $operationName
            Target UID:       ${targetUid ?: "N/A"}
            Function Name:    ${functionName ?: "N/A"}
            Error Source:     $errorSource
            Error Code:       $errorCode
            Backend Message:  ${backendMessage ?: "None"}
            User Message:     $userMessage
            Exception Class:  ${throwable.javaClass.name}
            ================================================================
            """.trimIndent(),
            throwable
        )

        return ParsedErrorInfo(
            operationName = operationName,
            functionName = functionName,
            targetUid = targetUid,
            errorSource = errorSource,
            errorCode = errorCode,
            backendMessage = backendMessage,
            userFriendlyMessage = userMessage
        )
    }

    fun formatUserMessage(
        operationName: String,
        throwable: Throwable,
        targetUid: String? = null,
        functionName: String? = null
    ): String {
        return parseAndLog(operationName, throwable, targetUid, functionName).userFriendlyMessage
    }
}
