package com.matheustgp.brasillauncher.utils

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * [AndroidUtil.kt](https://github.com/FCL-Team/FoldCraftLauncher/blob/3b828ee/FCLLibrary/src/main/java/com/matheustgp/brasillauncher/utils/AndroidUtil.kt)
 */
class AndroidUtil {
    companion object {
        fun getElfArchFromZip(zipFile: File, elfEntryPath: String): String {
            var arch = ""
            try {
                ZipFile(zipFile).let { zip ->
                    val entry = zip.entries().toList().find { it.name == elfEntryPath }
                    if (entry == null || entry.isDirectory) {
                        return@let
                    }
                    zip.getInputStream(entry).let { stream ->
                        DataInputStream(stream).let { dataStream ->
                            val magic = ByteArray(4)
                            dataStream.readFully(magic)
                            if (!(magic[0] == 0x7F.toByte() && magic[1] == 'E'.toByte() &&
                                        magic[2] == 'L'.toByte() && magic[3] == 'F'.toByte())
                            ) {
                                return@let
                            }
                            val eIdentRest = ByteArray(12)
                            dataStream.readFully(eIdentRest)
                            val eiData = eIdentRest[1].toInt()
                            dataStream.skipBytes(2)
                            val machineBytes = ByteArray(2)
                            dataStream.readFully(machineBytes)
                            val byteOrder = when (eiData) {
                                1 -> ByteOrder.LITTLE_ENDIAN
                                2 -> ByteOrder.BIG_ENDIAN
                                else -> ByteOrder.LITTLE_ENDIAN
                            }
                            val machineType = ByteBuffer.wrap(machineBytes)
                                .order(byteOrder)
                                .short.toInt() and 0xFFFF
                            arch = when (machineType) {
                                0x03 -> "x86"
                                0x3E -> "x86_64"
                                0x28 -> "ARM"
                                0xB7 -> "AArch64"
                                0x08 -> "MIPS"
                                0xF3 -> "RISC-V"
                                0x2A -> "SPARC"
                                0x18 -> "ARM64"
                                else -> ""
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
            return arch
        }
    }
}