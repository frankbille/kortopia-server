package dk.frankbille.kortopia.server.feed

import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class FeedServiceTest {

    private val server = Server.shared
    private val feedService get() = server.bean<FeedService>()

    @BeforeEach
    fun reset() = server.reset()

    @Test
    fun `the number is only raised when something was written with it`() {
        val before = findLastRevision()

        feedService.write(FeedName.CARDS) { "nothing to write" }
        assertThat(findLastRevision()).isEqualTo(before)

        val used = feedService.write(FeedName.CARDS) { it.revision }
        assertThat(used).isEqualTo(before + 1)
        assertThat(findLastRevision()).isEqualTo(used)
    }

    @Test
    fun `nothing is saved when it fails, also when a phone hangs up in the middle`() {
        val before = findLastRevision()

        for (failure in listOf(IllegalStateException("broken"), IOException("hung up"))) {
            assertThatThrownBy {
                feedService.write<Unit>(FeedName.CARDS) { change ->
                    server.jdbcTemplate.update(
                        "UPDATE feed SET rev = ? WHERE name = ?",
                        change.revision,
                        FeedName.CARDS.id,
                    )
                    throw failure
                }
            }.satisfiesAnyOf(
                { assertThat(it).isSameAs(failure) },
                { assertThat(it).hasCause(failure) },
            )
            assertThat(findLastRevision()).isEqualTo(before)
        }
    }

    @Test
    fun `a second writer waits for the first, and gets the next number`() {
        val isFirstInside = CountDownLatch(1)
        val mayFirstFinish = CountDownLatch(1)
        val first =
            CompletableFuture.supplyAsync {
                feedService.write(FeedName.CARDS) { change ->
                    isFirstInside.countDown()
                    mayFirstFinish.await(10, TimeUnit.SECONDS)
                    change.revision
                }
            }
        assertThat(isFirstInside.await(10, TimeUnit.SECONDS)).isTrue()

        val second = CompletableFuture.supplyAsync { feedService.write(FeedName.CARDS) { it.revision } }
        assertThatThrownBy { second.get(300, TimeUnit.MILLISECONDS) }.isInstanceOf(TimeoutException::class.java)

        mayFirstFinish.countDown()
        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(first.get(10, TimeUnit.SECONDS) + 1)
    }

    private fun findLastRevision(): Long = feedService.findLastRevision(FeedName.CARDS)
}
