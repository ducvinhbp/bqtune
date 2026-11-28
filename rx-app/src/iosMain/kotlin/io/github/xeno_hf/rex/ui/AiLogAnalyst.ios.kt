package io.github.xeno_hf.rex.ui

actual suspend fun queryOnlineAi(apiKey: String, prompt: String): String {
    val summary = prompt.substringAfter("Dữ liệu:\n")
    return "⚠️ AI Online chưa hỗ trợ trực tiếp trên iOS Native.\n\n📊 PHÂN TÍCH KỸ THUẬT TỰ ĐỘNG:\n$summary"
}
