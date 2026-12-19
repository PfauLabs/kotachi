package demo

import java.util.concurrent.CompletableFuture
import kotlin.test.Test

class MainTest {
    @Test
    fun `shipper uses custom test lambdas`() {
        val shipper = Shipper({ true }, { CompletableFuture.completedFuture(true) }, { 0L })
        shipper.ship(listOf("test"))
    }
}
