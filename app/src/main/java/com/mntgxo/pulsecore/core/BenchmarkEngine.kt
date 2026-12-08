package com.mntgxo.pulsecore.core

import android.content.Context
import com.mntgxo.pulsecore.model.BenchmarkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.sqrt

/**
 * PulseScore Real Micro-Benchmark Engine.
 *
 * Measures genuine device responsiveness across 4 axes:
 * 1. Memory sequential copy bandwidth (MB/s)
 * 2. Multi-core CPU compute throughput (kOps/s)
 * 3. Internal flash sequential write & read speed (MB/s)
 * 4. Allocation & GC reclaim latency (ms)
 */
class BenchmarkEngine(private val context: Context) {

    suspend fun runFullBenchmark(
        tag: String,
        ramAvailableMb: Float,
        tempC: Float,
        onStage: (Float, String) -> Unit
    ): BenchmarkResult = withContext(Dispatchers.Default) {
        // 1. Memory Bandwidth
        onStage(0.15f, "Testing memory copy bandwidth…")
        val memMbSec = measureMemoryBandwidth()

        // 2. Multi-Core CPU Compute
        onStage(0.42f, "Testing multi-core CPU throughput…")
        val cpuKOpsSec = measureMultiCoreCpu()

        // 3. Internal Storage I/O
        onStage(0.70f, "Testing storage sequential write & read…")
        val (writeMbSec, readMbSec) = withContext(Dispatchers.IO) { measureStorageIo() }

        // 4. GC & Allocation Reclaim Latency
        onStage(0.90f, "Measuring GC reclaim latency…")
        val gcLatencyMs = measureGcLatency()

        // Weighted composite PulseScore (normalized to intuitive 0..10000 range)
        val memScore = (memMbSec * 0.55f).coerceAtMost(3200f)
        val cpuScore = (cpuKOpsSec * 1.15f).coerceAtMost(3200f)
        val ioScore = ((writeMbSec * 1.8f) + (readMbSec * 0.9f)).coerceAtMost(2400f)
        val gcScore = (1200f - (gcLatencyMs * 6f)).coerceIn(100f, 1200f)
        val composite = (memScore + cpuScore + ioScore + gcScore).toInt().coerceIn(100, 10_000)

        onStage(1.0f, "Benchmark complete!")

        BenchmarkResult(
            id = UUID.randomUUID().toString().take(8),
            timestampMs = System.currentTimeMillis(),
            tag = tag.ifBlank { "Manual Run" },
            compositeScore = composite,
            memoryBandwidthMbSec = memMbSec,
            cpuOpsPerSecK = cpuKOpsSec,
            storageWriteMbSec = writeMbSec,
            storageReadMbSec = readMbSec,
            gcLatencyMs = gcLatencyMs,
            ramAvailableMbAtRun = ramAvailableMb,
            tempCAtRun = tempC
        )
    }

    private fun measureMemoryBandwidth(): Float {
        val blockBytes = 8 * 1024 * 1024 // 8 MB buffer
        val iterations = 24              // 192 MB copied total
        val src = ByteArray(blockBytes) { (it and 0xFF).toByte() }
        val dst = ByteArray(blockBytes)
        // Warmup
        System.arraycopy(src, 0, dst, 0, blockBytes)

        val startNs = System.nanoTime()
        var checksum = 0
        for (i in 0 until iterations) {
            System.arraycopy(src, 0, dst, 0, blockBytes)
            checksum += dst[i * 1024].toInt()
        }
        val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
        if (checksum == Int.MIN_VALUE) return 0f
        val totalMb = (blockBytes.toDouble() * iterations * 2.0) / (1024.0 * 1024.0) // read + write
        return (totalMb / elapsedSec).toFloat()
    }

    private suspend fun measureMultiCoreCpu(): Float = coroutineScope {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 16)
        val limitPerThread = 22_000
        val startNs = System.nanoTime()
        val jobs = (0 until threads).map { worker ->
            async(Dispatchers.Default) {
                var primeCount = 0
                val startN = 3 + worker * 2
                var n = startN
                var ops = 0
                while (ops < limitPerThread) {
                    val root = sqrt(n.toDouble()).toInt()
                    var isPrime = true
                    var d = 3
                    while (d <= root) {
                        if (n % d == 0) {
                            isPrime = false
                            break
                        }
                        d += 2
                    }
                    if (isPrime) primeCount++
                    n += threads * 2
                    ops++
                }
                primeCount
            }
        }
        val totalPrimes = jobs.awaitAll().sum()
        val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
        if (totalPrimes < 0) return@coroutineScope 0f
        val totalOpsK = (threads * limitPerThread) / 1000.0
        (totalOpsK / elapsedSec).toFloat()
    }

    private fun measureStorageIo(): Pair<Float, Float> {
        val tempFile = File(context.cacheDir, "pulsecore_io_bench.tmp")
        val chunkSize = 256 * 1024 // 256 KB
        val chunks = 96            // 24 MB test file
        val buffer = ByteArray(chunkSize) { ((it * 31) and 0xFF).toByte() }
        val totalMb = (chunkSize.toDouble() * chunks) / (1024.0 * 1024.0)

        return try {
            val wStart = System.nanoTime()
            FileOutputStream(tempFile).use { fos ->
                repeat(chunks) { fos.write(buffer) }
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            val wSec = ((System.nanoTime() - wStart).coerceAtLeast(1L)) / 1_000_000_000.0
            val writeSpeed = (totalMb / wSec).toFloat()

            val readBuf = ByteArray(chunkSize)
            val rStart = System.nanoTime()
            var totalRead = 0L
            FileInputStream(tempFile).use { fis ->
                while (true) {
                    val n = fis.read(readBuf)
                    if (n <= 0) break
                    totalRead += n
                }
            }
            val rSec = ((System.nanoTime() - rStart).coerceAtLeast(1L)) / 1_000_000_000.0
            val readSpeed = ((totalRead / (1024.0 * 1024.0)) / rSec).toFloat()
            writeSpeed to readSpeed
        } catch (_: Throwable) {
            0f to 0f
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun measureGcLatency(): Float {
        val startNs = System.nanoTime()
        val churn = ArrayList<ByteArray>(32)
        repeat(32) {
            churn.add(ByteArray(256 * 1024))
        }
        churn.clear()
        System.gc()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        return elapsedMs.toFloat().coerceIn(0.1f, 500f)
    }
}
