package com.makeuphouse.visualfinderlite.excel

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import com.makeuphouse.visualfinderlite.web.ImageSniffer
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

/** Convert only the private candidate copy. Excel continues embedding exclusively JPEG or PNG. */
internal object CandidateImage {
    private const val MAX_BYTES=32L*1024*1024
    private const val LONG_EDGE=3000

    fun kind(file:File):ImageSniffer.Kind {
        require(file.length() in 1..MAX_BYTES){"حجم صورة غير آمن"}
        val head=ByteArray(32)
        val count=file.inputStream().use{it.read(head)}
        return ImageSniffer.detect(head.copyOf(count.coerceAtLeast(0)))
            ?:throw IllegalArgumentException("الملف لا يحتوي على صورة معروفة")
    }

    /** Returns the original temporary file for a compatible JPEG/PNG, with no recompression. */
    fun compatibleCopy(input:File):File {
        val format=kind(input)
        if(format==ImageSniffer.JPEG||format==ImageSniffer.PNG)return input
        val bitmap=try{
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)){decoder,info,_->
                val w=info.size.width;val h=info.size.height
                require(w in 1..32768 && h in 1..32768 && w.toLong()*h<=150_000_000L){"أبعاد الصورة تتجاوز الحد الآمن"}
                val edge=maxOf(w,h)
                if(edge>LONG_EDGE){
                    val scale=LONG_EDGE.toDouble()/edge
                    decoder.setTargetSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1))
                }
                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
        }catch(e:ImageDecoder.DecodeException){
            throw IllegalArgumentException("تعذر فتح هذه الصورة بصيغتها على الجهاز. جرّب نسخة JPEG أو PNG.",e)
        }
        val output=File(input.parentFile,"converted_${UUID.randomUUID()}.part")
        try{
            FileOutputStream(output).use{out->
                val encoder=if(bitmap.hasAlpha())Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                check(bitmap.compress(encoder,96,out)){"تعذر تجهيز صورة متوافقة مع Excel"}
                out.fd.sync()
            }
            require(output.length() in 1..MAX_BYTES){"حجم الصورة المحولة يتجاوز الحد الآمن"}
            return output
        }catch(e:Exception){output.delete();throw e}
        finally{bitmap.recycle()}
    }
}
