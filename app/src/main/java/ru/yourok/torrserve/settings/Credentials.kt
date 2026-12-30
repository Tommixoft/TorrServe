package ru.yourok.torrserve.settings

import com.google.gson.Gson

/** Login of a TorrServer, entered as `user:password`; only the password may contain colons. */
data class Credentials(val user: String, val password: String) {

    /** Content of the server's accounts file. */
    fun toAccountsJson(): String = Gson().toJson(mapOf(user to password))

    companion object {
        fun parse(auth: String): Credentials? {
            val user = auth.substringBefore(':', "")
            return if (user.isEmpty()) null else Credentials(user, auth.substringAfter(':'))
        }
    }
}
