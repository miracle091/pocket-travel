package android.webkit

/** In questo package perche' il costruttore di WebResourceError non si vede da fuori. */
class FakeWebResourceError(private val code: Int, private val text: String = "") : WebResourceError() {
    override fun getErrorCode() = code
    override fun getDescription() = text
}
