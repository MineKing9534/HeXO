package de.mineking.hexo.game.model

data class DataProvider(val id: String, val label: String) {
    companion object {
        val HMD = DataProvider("hmd", "HMD")
        val HDS = DataProvider("hds", "HDS")
    }
}
