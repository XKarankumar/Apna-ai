package com.example.security

import java.security.MessageDigest

object PathSecurityValidator {

    private val SAFE_PATH_REGEX = Regex("^[a-zA-Z0-9._/\\-]+$")

    fun validateRelativePath(path: String): Result<String> {
        val normalized = path.trim()
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("File path cannot be empty."))
        }
        if (normalized.length > 260) {
            return Result.failure(IllegalArgumentException("File path exceeds 260 character limit."))
        }
        if (normalized.contains('\u0000')) {
            return Result.failure(SecurityException("Null byte detected in file path: $normalized"))
        }
        if (normalized.startsWith("/") || normalized.startsWith("\\")) {
            return Result.failure(SecurityException("Absolute file path rejected: $normalized"))
        }
        if (normalized.contains("\\")) {
            return Result.failure(SecurityException("Backslash path separator rejected: $normalized"))
        }
        if (Regex("^[a-zA-Z]:").containsMatchIn(normalized)) {
            return Result.failure(SecurityException("Drive prefix rejected: $normalized"))
        }
        val segments = normalized.split("/")
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            return Result.failure(SecurityException("Path traversal or invalid segment rejected: $normalized"))
        }
        if (!SAFE_PATH_REGEX.matches(normalized)) {
            return Result.failure(IllegalArgumentException("Path contains unsupported characters: $normalized"))
        }
        return Result.success(normalized)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
