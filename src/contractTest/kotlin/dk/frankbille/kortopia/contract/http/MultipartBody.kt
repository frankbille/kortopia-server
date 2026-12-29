package dk.frankbille.kortopia.contract.http

import java.io.ByteArrayOutputStream

/** Files in one request, as a form in a browser sends them. */
class MultipartBody(
    files: List<Pair<String, ByteArray>>,
) {

    private val boundary = "between-the-files-of-moss-hollow"

    val contentType = "multipart/form-data; boundary=$boundary"

    val bytes: ByteArray = ByteArrayOutputStream().use { out ->
        for ((name, content) in files) {
            out.writeBytes("--$boundary\r\n".toByteArray())
            out.writeBytes("Content-Disposition: form-data; name=\"$name\"; filename=\"picture\"\r\n".toByteArray())
            out.writeBytes("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
            out.writeBytes(content)
            out.writeBytes("\r\n".toByteArray())
        }
        out.writeBytes("--$boundary--\r\n".toByteArray())
        out.toByteArray()
    }
}
