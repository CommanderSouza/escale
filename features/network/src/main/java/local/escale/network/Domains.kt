// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.LongBuffer
import java.nio.channels.FileChannel

/** Domain names, compared without case and without the dot at the end. */
object Domains {
    private val form = Regex("([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\\.)*[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")

    /** The name in its one form, or null when [text] is none. Takes a web address too. */
    fun clean(text: String): String? {
        val host = text.trim().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("*.").trimEnd('.')
        val ascii = runCatching { java.net.IDN.toASCII(host) }.getOrNull()?.lowercase() ?: return null
        return ascii.takeIf { '.' in it && it.length <= 253 && form.matches(it) && parseAddress(it) == null }
    }

    /** The name itself, then each domain above it: a.b.c, b.c, c. */
    fun upwards(name: String): Sequence<String> = generateSequence(name) { it.substringAfter('.', "").ifEmpty { null } }

    /** The rule of the closest domain, or null without one. */
    fun rule(rules: Map<String, Boolean>, name: String): Boolean? = if (rules.isEmpty()) null else upwards(name).firstNotNullOfOrNull { rules[it] }

    /** 64 bits of a name: among a million names, the chance that two share them is one in tens of millions. */
    internal fun hash(name: String, exact: Boolean): Long {
        var hash = -0x340d631b7bdddcdbL // FNV-1a
        if (exact) hash = (hash xor 0x3d) * 0x100000001b3L
        for (letter in name) hash = (hash xor letter.code.toLong()) * 0x100000001b3L
        hash = (hash xor (hash ushr 33)) * -0xae502812aa7333L // and Murmur3's finish, to spread the bits
        hash = (hash xor (hash ushr 33)) * -0x3b314601e57a13adL
        return hash xor (hash ushr 33)
    }
}

/** What one line of a list means. */
internal class ListLine(val name: String, val blocks: Boolean, val exact: Boolean)

/**
 * Reads the lists people publish: hosts files (0.0.0.0 ads.example), Adblock rules for DNS
 * (||ads.example^, @@||fine.example^) and plain names. By AdGuard's conventions, a hosts line or a plain
 * name is that name alone, an Adblock rule or *.name takes the subdomains along.
 */
internal object ListReader {
    private val hostsAddresses = setOf("0.0.0.0", "127.0.0.1", "::", "::1")

    fun line(raw: String): ListLine? {
        val line = raw.trim()
        if (line.isEmpty() || line[0] == '!' || line[0] == '#' || line[0] == '[') return null
        if (line.startsWith("||") || line.startsWith("@@||")) {
            val blocks = !line.startsWith("@@")
            val rule = line.removePrefix("@@").removePrefix("||")
            val end = rule.indexOf('^').takeIf { it > 0 } ?: return null
            // Options narrow a rule in ways that only a browser knows, except for this one.
            if (rule.substring(end + 1).removeSuffix("|") !in listOf("", "\$important")) return null
            val name = Domains.clean(rule.substring(0, end)) ?: return null
            return ListLine(name, blocks, exact = false)
        }
        val words = line.substringBefore('#').trim().split(' ', '\t').filter { it.isNotEmpty() }
        val name = when {
            words.size == 1 -> words[0]
            words.size == 2 && words[0] in hostsAddresses -> words[1]
            else -> return null
        }
        if ('/' in name || ':' in name) return null
        return ListLine(Domains.clean(name) ?: return null, blocks = true, exact = !name.startsWith("*."))
    }
}

/**
 * A list, compiled to the sorted hashes of its names: 8 bytes for each. Android pages the file in
 * and out as needed, so that a big list takes little memory.
 */
class BlockList private constructor(private val blocked: LongBuffer, private val allowed: LongBuffer) {
    val size get() = blocked.limit()

    fun blocks(name: String): Boolean {
        if (Domains.hash(name, exact = true) in allowed) return false
        if (Domains.hash(name, exact = true) in blocked) return true
        for (domain in Domains.upwards(name)) {
            val hash = Domains.hash(domain, exact = false)
            if (hash in allowed) return false
            if (hash in blocked) return true
        }
        return false
    }

    private operator fun LongBuffer.contains(hash: Long): Boolean {
        var low = 0
        var high = limit() - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val value = get(middle)
            if (value < hash) low = middle + 1 else if (value > hash) high = middle - 1 else return true
        }
        return false
    }

    companion object {
        private const val MAGIC = 0x45534e4c00000001L // "ESNL", version 1
        private const val HEADER = 24L

        /** Compiles a list into [file] and returns how many names it blocks. */
        @Throws(IOException::class)
        fun compile(source: BufferedReader, file: File): Int {
            val blocked = Hashes()
            val allowed = Hashes()
            source.forEachLine { raw ->
                ListReader.line(raw)?.let { (if (it.blocks) blocked else allowed).add(Domains.hash(it.name, it.exact)) }
            }
            val block = blocked.sorted()
            val allow = allowed.sorted()
            NetworkStore.replace(file) { fresh ->
                DataOutputStream(fresh.outputStream().buffered(1 shl 16)).use { out ->
                    out.writeLong(MAGIC)
                    out.writeLong(block.size.toLong())
                    out.writeLong(allow.size.toLong())
                    for (hash in block) out.writeLong(hash)
                    for (hash in allow) out.writeLong(hash)
                }
            }
            return block.size
        }

        /** Null when there is no such file, or it is no compiled list. */
        fun open(file: File): BlockList? = try {
            RandomAccessFile(file, "r").use { source ->
                val magic = source.readLong()
                val blocked = source.readLong()
                val allowed = source.readLong()
                if (magic != MAGIC || source.length() != HEADER + 8 * (blocked + allowed)) null
                else BlockList(
                    source.channel.map(FileChannel.MapMode.READ_ONLY, HEADER, 8 * blocked).asLongBuffer(),
                    source.channel.map(FileChannel.MapMode.READ_ONLY, HEADER + 8 * blocked, 8 * allowed).asLongBuffer(),
                )
            }
        } catch (_: IOException) {
            null
        }
    }

    /** A growing array of longs, without an object for each. */
    private class Hashes {
        private var values = LongArray(1 shl 12)
        private var count = 0

        fun add(value: Long) {
            if (count == values.size) values = values.copyOf(count * 2)
            values[count++] = value
        }

        fun sorted(): LongArray {
            values.sort(0, count)
            var kept = 0
            for (i in 0 until count) if (i == 0 || values[i] != values[i - 1]) values[kept++] = values[i]
            return values.copyOf(kept)
        }
    }
}
