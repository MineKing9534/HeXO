package de.mineking.hexo.game.model

data class DataProvider(val id: String, val label: String, val iconUrl: String? = null) {
    companion object {
        val HMD = DataProvider("hmd", "HMD", "https://hexo.mineking.dev/favicon.png")
        val HDS = DataProvider("hds", "HDS", "https://hexo.did.science/favicon.png")
    }
}
