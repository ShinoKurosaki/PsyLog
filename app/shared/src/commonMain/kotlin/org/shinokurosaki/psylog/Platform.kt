package org.shinokurosaki.psylog

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
