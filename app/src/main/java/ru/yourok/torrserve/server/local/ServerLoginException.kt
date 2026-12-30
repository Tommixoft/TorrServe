package ru.yourok.torrserve.server.local

import java.io.IOException

/** The local server has to ask for a login, but there is none it could use. */
class ServerLoginException(message: String) : IOException(message)
