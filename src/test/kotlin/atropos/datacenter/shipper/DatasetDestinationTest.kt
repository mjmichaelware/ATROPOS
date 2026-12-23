/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.shipper

import atropos.core.memory.EpisodicMemoryRecord
import atropos.core.memory.NeuralMemoryDopamineSync
import atropos.core.verification.charter.Charter
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-own-destination-01",
    guards = ["SD12-HV-07"],
    statement = "If records leave this installation, then its owner named the place they go to; nobody's account is built in.",
    hit = "Without a named dataset nothing is sent even with a key, and a named one is the one that is used.",
    miss = "The records of a stranger's installation go to the account of the person who wrote the program.",
    reviewBy = "2027-06-23"
)
class DatasetDestinationTest {
    @Test
    fun nobody_is_named_until_the_owner_names_a_dataset() {
        assertEquals("", DatasetDestination.named(emptyMap()))
        assertEquals("", DatasetDestination.named(mapOf("ATROPOS_HF_DATASET_REPO" to "  ", "HF_TOKEN" to "hf_key")))
        assertEquals("me/records", DatasetDestination.named(mapOf("ATROPOS_HF_DATASET_REPO" to " me/records ")))
        assertEquals("me/older", DatasetDestination.named(mapOf("ATROPOS_DATASET_REPO" to "me/older")))
    }

    @Test
    fun a_key_alone_sends_nothing() {
        val calls = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> calls.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close() }
        server.start()
        try {
            val shipper = HuggingFaceShipper(DatasetDestination.named(emptyMap()), "hf_key", "http://127.0.0.1:${server.address.port}", firstWaitMillis = 1)
            assertFalse(shipper.streamBatch(listOf(mapOf("private" to "record"))))
            assertEquals(0, calls.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun what_was_learned_stays_here_too_until_a_dataset_is_named() {
        val sentTo = mutableListOf<String>()
        val sync = NeuralMemoryDopamineSync(Files.createTempDirectory("destination"), ship = { dataset, _, _ -> sentTo += dataset; true })
        sync.recordTrajectory(EpisodicMemoryRecord("one", "own", 5L, "sha", 1.0, emptyList()))

        assertFalse(sync.pushDopamineSync(DatasetDestination.named(emptyMap()), "hf_key"))
        assertEquals(emptyList(), sentTo)
        sync.pushDopamineSync("me/records", "hf_key")
        assertEquals(listOf("me/records"), sentTo)
    }
}
