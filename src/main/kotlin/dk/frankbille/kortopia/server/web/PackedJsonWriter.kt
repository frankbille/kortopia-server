package dk.frankbille.kortopia.server.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream

private const val BUFFER_SIZE = 32 * 1024
private val REFUSED_WEIGHT = Regex("q=0(\\.0*)?")

/**
 * Answers with JSON that is mostly base64 of something that can't be compressed. Packing takes away the third that base64
 * adds, and Tomcat would do that too. But it also looks for text that is repeated, which takes four times as long and finds
 * nothing. With several phones at once, that is what would slow everybody else down.
 */
@Component
class PackedJsonWriter(
    private val objectMapper: ObjectMapper,
) {

    fun write(
        request: HttpServletRequest,
        response: HttpServletResponse,
        body: Any,
    ) {
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        response.addHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING)
        if (request.takesGzip()) {
            // Tomcat leaves an answer alone that says it is packed.
            response.setHeader(HttpHeaders.CONTENT_ENCODING, "gzip")
            QuickGzipOutputStream(response.outputStream).use { objectMapper.writeValue(it, body) }
        } else {
            objectMapper.writeValue(response.outputStream, body)
        }
    }

    private fun HttpServletRequest.takesGzip(): Boolean =
        getHeaders(HttpHeaders.ACCEPT_ENCODING)
            .asSequence()
            .flatMap { it.split(',') }
            .map { encoding -> encoding.split(';').map { it.trim().lowercase() } }
            .any { it.first() == "gzip" && it.drop(1).none(REFUSED_WEIGHT::matches) }
}

private class QuickGzipOutputStream(
    output: OutputStream,
) : GZIPOutputStream(output, BUFFER_SIZE) {

    init {
        def.setStrategy(Deflater.HUFFMAN_ONLY)
    }
}
