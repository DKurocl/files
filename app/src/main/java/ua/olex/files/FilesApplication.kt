package ua.olex.files

import android.app.Application

/** Holds the one set of services, so the activity, the operation service and the tests all see the same operations. */
class FilesApplication : Application() {
    val services: FilesServices by lazy { createFilesServices(this) }
}
