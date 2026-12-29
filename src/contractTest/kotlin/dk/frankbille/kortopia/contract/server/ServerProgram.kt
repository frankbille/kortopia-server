package dk.frankbille.kortopia.contract.server

import java.nio.file.Path

/**
 * A version of the server that can be started: a jar file with everything it needs beside it, as in the image.
 *
 * @param options for Java, on top of those from the image
 */
class ServerProgram(
    val jar: Path,
    val options: List<String> = emptyList(),
) {

    companion object {

        /**
         * What `main` published last before the inside of the server was rewritten, from commit 664a715. The tests that
         * go from the old version to the new one start with it. It is given by its checksum, so it is the same image
         * for ever. Never change it to a newer one: a server that is in use has data that this version wrote.
         */
        private const val IMAGE_BEFORE_THE_REWRITE =
            "ghcr.io/frankbille/kortopia-server@sha256:710d53bc5fd12e73c55b44655ab599e7635001668b5cd515b2de41563170b382"

        val beforeTheRewrite: ServerProgram by lazy {
            PublishedImage(IMAGE_BEFORE_THE_REWRITE).program()
        }

        /** The code in the checkout, or the image in `-PcontractImage=`. */
        val underTest: ServerProgram by lazy {
            val image = System.getProperty("contract.image")
            val program = if (image == null) {
                BuiltProgram(Path.of(System.getProperty("contract.program"))).unpacked()
            } else {
                PublishedImage(image).program()
            }
            ClassArchive.of(program)
        }
    }
}
