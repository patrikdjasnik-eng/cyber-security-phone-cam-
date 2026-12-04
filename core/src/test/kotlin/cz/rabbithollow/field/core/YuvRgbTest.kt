package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class YuvRgbTest {
    @Test fun preservesBlackWhiteEdgesWithoutCompression() {
        val y=YuvRgb.Plane(ByteBuffer.wrap(byteArrayOf(16,235.toByte(),235.toByte(),16)),2,1)
        val chroma=YuvRgb.Plane(ByteBuffer.wrap(byteArrayOf(128.toByte())),1,1)
        assertArrayEquals(intArrayOf(0xFF000000.toInt(),0xFFFEFEFE.toInt(),0xFFFEFEFE.toInt(),0xFF000000.toInt()),YuvRgb.convert(2,2,y,chroma,chroma))
    }
    @Test fun respectsBufferPositionRowPaddingAndChromaPixelStride() {
        val yy=ByteBuffer.wrap(byteArrayOf(0,16,235.toByte(),0,0,235.toByte(),16));yy.position(1)
        val chroma=ByteBuffer.wrap(byteArrayOf(0,128.toByte(),99));chroma.position(1)
        val result=YuvRgb.convert(2,2,YuvRgb.Plane(yy,4,1),YuvRgb.Plane(chroma,3,2),YuvRgb.Plane(chroma,3,2))
        assertEquals(0xFF000000.toInt(),result[0]);assertEquals(0xFFFEFEFE.toInt(),result[1]);assertEquals(0xFF000000.toInt(),result[3])
    }
}
