package com.matheustgp.brasillauncher.utils.stringutils

import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern

class StringUtilsKt {
    companion object {
        @JvmStatic
        fun containsSubstring(input: String, substring: String, caseSensitive: Boolean): Boolean {
            val adjustedInput = if (caseSensitive) input else input.lowercase(Locale.getDefault())
            val adjustedSubstring =
                if (caseSensitive) substring else substring.lowercase(Locale.getDefault())
            val regex = Pattern.quote(adjustedSubstring)
            val compiledPattern = Pattern.compile(regex)
            val matcher = compiledPattern.matcher(adjustedInput)
            return matcher.find()
        }

        @JvmStatic
        fun isBlank(string: String?): Boolean = string.isNullOrBlank()

        @JvmStatic
        fun isNotBlank(string: String?): Boolean = string?.isNotBlank() ?: false

        @JvmStatic
        fun isEmptyOrBlank(string: String): Boolean = string.isEmpty() || string.isBlank()

        @JvmStatic
        fun removeSuffix(string: String, suffix: String) = string.removeSuffix(suffix)

        @JvmStatic
        fun removePrefix(string: String, prefix: String) = string.removePrefix(prefix)

        @JvmStatic
        fun decodeUnicode(input: String): String {
            val regex = """\\u([0-9a-fA-F]{4})""".toRegex()
            var result = input
            regex.findAll(input).forEach { match ->
                val unicode = match.groupValues[1]
                val char = Character.toChars(unicode.toInt(16))[0]
                result = result.replace(match.value, char.toString())
            }
            return result
        }

        @JvmStatic
        fun generateUniqueUUID(
            processString: ((String) -> String)? = null,
            checkForConflict: ((String) -> Boolean)? = null
        ): String {
            val uuid = UUID.randomUUID().toString().lowercase()
            val progressedUuid = processString?.invoke(uuid) ?: uuid
            return if (checkForConflict?.invoke(progressedUuid) == true) {
                generateUniqueUUID(processString, checkForConflict)
            } else {
                progressedUuid
            }
        }
    }
}