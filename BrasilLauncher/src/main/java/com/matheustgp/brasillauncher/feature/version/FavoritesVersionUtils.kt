package com.matheustgp.brasillauncher.feature.version

import com.matheustgp.brasillauncher.feature.version.VersionsManager

class FavoritesVersionUtils private constructor() {
    companion object {
        private inline fun modifyFavorites(action: (MutableMap<String, MutableSet<String>>) -> Unit) {
            VersionsManager.currentGameInfo.apply {
                action(favoritesMap)
                saveCurrentInfo()
            }
        }

        /**
         * Renomeia a versão em todos os favoritos (a gravação é feita de uma vez só).
         */
        fun renameVersion(oldName: String, newName: String) = modifyFavorites { map ->
            map.values.forEach { versions ->
                if (oldName in versions) {
                    versions.remove(oldName)
                    versions.add(newName)
                }
            }
        }
    }
}
