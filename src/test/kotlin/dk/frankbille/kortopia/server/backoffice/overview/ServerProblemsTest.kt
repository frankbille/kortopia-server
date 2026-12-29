package dk.frankbille.kortopia.server.backoffice.overview

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ServerProblemsTest {

    @Test
    fun `the disk is nearly full under a gigabyte or a twentieth`() {
        val gigabyte = 1_000_000_000L
        assertThat(ServerProblems.isNearlyFull(DiskSpace(gigabyte, 10 * gigabyte))).isFalse()
        assertThat(ServerProblems.isNearlyFull(DiskSpace(gigabyte - 1, 10 * gigabyte))).isTrue()
        assertThat(ServerProblems.isNearlyFull(DiskSpace(5 * gigabyte, 100 * gigabyte))).isFalse()
        assertThat(ServerProblems.isNearlyFull(DiskSpace(5 * gigabyte - 1, 100 * gigabyte))).isTrue()
        assertThat(
            ServerProblems.find(1, 1, emptyList(), DiskSpace(gigabyte / 2, 10 * gigabyte)),
        ).containsExactly("The disk is nearly full: 500.0 MB is free")
    }
}
