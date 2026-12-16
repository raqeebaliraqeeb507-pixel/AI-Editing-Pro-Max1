package com.aiediting.promax
object SafetyGuard {
    private val blocked = listOf("nude","nudity","nsfw","porn","xxx","sex","naked","bikini","gandi","nangi","fahash","blood","gore","deepfake")
    fun isPromptSafe(prompt: String): Boolean {
        val clean = prompt.lowercase().trim()
        return clean.isNotEmpty() && blocked.none { clean.contains(it) }
    }
}
