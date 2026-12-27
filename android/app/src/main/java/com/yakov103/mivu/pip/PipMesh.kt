package com.yakov103.mivu.pip

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * `pip.mesh`, laid out as iOS `PipRenderer.init` documents: vertex, index, joint and shaped vertex counts, the joints
 * (parent, rest position), the vertices, the first of them again for each sculpted pose, and the indices.
 */
class PipMesh private constructor(
    val vertices: ByteBuffer, val shapes: List<ByteBuffer>, val indices: ByteBuffer, private val parents: IntArray, private val rest: Array<Vec>,
) {
    val vertexCount get() = vertices.capacity() / VERTEX
    val shapedCount get() = shapes[0].capacity() / SHAPE
    val indexCount get() = indices.capacity() / 2

    fun skeleton() = PipSkeleton(parents, rest)

    companion object {
        /** Bytes a vertex: position 3f, normal and material 4b, uv 2 half, joints 4b, weights 4b. */
        const val VERTEX = 28
        /** Bytes a sculpted vertex: the same with two more halves after uv. */
        const val SHAPE = 32
        /** The poses his other bodies were sculpted in, in the file's order. */
        val SCULPTED = listOf("standing", "sitting", "asleep")

        fun parse(bytes: ByteArray): PipMesh {
            val file = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
            val (vertices, indices, joints, shaped) = List(4) { file.getInt(it * 4) }
            val start = 16 + joints * 16
            val shapes = start + vertices * VERTEX
            val end = shapes + SCULPTED.size * shaped * SHAPE
            check(joints == Joint.entries.size && bytes.size == end + indices * 2) { "pip.mesh has another layout" }
            fun part(at: Int, length: Int): ByteBuffer = file.duplicate().apply { position(at); limit(at + length) }.slice().order(ByteOrder.nativeOrder())
            return PipMesh(
                part(start, vertices * VERTEX), SCULPTED.indices.map { part(shapes + it * shaped * SHAPE, shaped * SHAPE) }, part(end, indices * 2),
                IntArray(joints) { file.getInt(16 + it * 16) }, Array(joints) { Vec(file.getFloat(20 + it * 16), file.getFloat(24 + it * 16), file.getFloat(28 + it * 16)) },
            )
        }
    }
}
