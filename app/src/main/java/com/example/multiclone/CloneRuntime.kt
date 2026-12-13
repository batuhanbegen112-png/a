package com.example.multiclone

interface CloneRuntime {
    val available: Boolean
    fun start(cloneId: Int): Result<Unit>
    fun stop(cloneId: Int)
    fun pid(cloneId: Int): Int?
}
