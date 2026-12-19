package com.lion.ossdiscovery.core.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

interface LinkClipboard {
    fun copy(label: String, text: String)
}

class AndroidLinkClipboard @Inject constructor(
    @ApplicationContext private val context: Context,
) : LinkClipboard {
    override fun copy(label: String, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
