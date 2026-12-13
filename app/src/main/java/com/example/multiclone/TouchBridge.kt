package com.example.multiclone

object TouchBridge {
    fun touchAction(host: String, user: Int) = "$host.mc.TOUCH.$user"
    fun readyAction(host: String) = "$host.mc.READY"
    fun permission(host: String) = "$host.permission.TOUCH"
}
