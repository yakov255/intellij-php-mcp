package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.openapi.updateSettings.impl.UpdateSettingsProvider

class CustomRepoProvider : UpdateSettingsProvider {
    override fun getPluginRepositories(): List<String> =
        listOf("https://yakov255.github.io/intellij-php-mcp/updatePlugins.xml")
}
