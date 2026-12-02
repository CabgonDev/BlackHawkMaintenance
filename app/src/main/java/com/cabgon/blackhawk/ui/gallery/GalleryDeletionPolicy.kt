package com.cabgon.blackhawk.ui.gallery

internal object GalleryDeletionPolicy {
    data class Paths(val original: String, val thumbnail: String?, val display: String?)

    suspend fun complete(
        postId: String,
        paths: Paths,
        deleteObject: suspend (String) -> Unit,
        finish: suspend () -> Unit
    ) {
        for (path in validatedPaths(postId, paths)) deleteObject(path)
        finish()
    }

    fun validatedPaths(postId: String, paths: Paths): List<String> {
        require(postId.isNotBlank() && postId.none { it in "/\\" }) { "Identificador de publicación inválido." }
        fun owned(path: String, directory: String): String {
            val prefix = "gallery/$directory/$postId."
            require(path.startsWith(prefix) && path.removePrefix(prefix).matches(Regex("[A-Za-z0-9]+"))) {
                "La ruta del archivo no pertenece a esta publicación."
            }
            return path
        }
        return listOfNotNull(
            owned(paths.original, "originals"),
            paths.thumbnail?.takeUnless { it.isEmpty() }?.let { owned(it, "thumbs") },
            paths.display?.takeUnless { it.isEmpty() }?.let { owned(it, "display") }
        )
    }
}
