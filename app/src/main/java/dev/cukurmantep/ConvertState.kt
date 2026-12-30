package dev.cukurmantep

/** Status konversi, dibagi antara [ConvertService] dan layar. */
object ConvertState {
    @Volatile var running = false
    @Volatile var percent = -1
    @Volatile var text = ""
}
