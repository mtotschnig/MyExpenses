package org.totschnig.myexpenses.util

fun joinArrays(a1: Array<String>?, a2: Array<String>?) = when {
    a1.isNullOrEmpty() -> a2
    a2.isNullOrEmpty() -> a1
    else -> a1 + a2
}
