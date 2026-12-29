package dk.frankbille.kortopia.contract.together

import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Does several things in threads of their own. */
object AtTheSameTime {

    /** All begin at the same moment. Gives what each came to, or fails as the first that failed. */
    fun <T> all(vararg work: () -> T): List<T> {
        val start = CyclicBarrier(work.size)
        return Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            val results: List<Future<T>> = work.map { one ->
                threads.submit(
                    Callable {
                        start.await()
                        one()
                    },
                )
            }
            results.map { it.get() }
        }
    }

    /** The same thing, this many times. */
    fun <T> times(
        count: Int,
        work: (Int) -> T,
    ): List<T> =
        all(*Array(count) { number -> { work(number) } })
}
