@file:JvmName("RepositoryExtensionsKt")

package ua.kpi.comsys.polyglot.kotlin

import ua.kpi.comsys.polyglot.java.JavaProductRepository

/** A Kotlin extension exposed to Java as RepositoryExtensionsKt.storeHeader(repo). */
fun JavaProductRepository.storeHeader(): String = "<< STORE: ${getStoreLocation()} >>"
