package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.NativeWorkspace
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

/** Original PNG bytes, never a path, URI, network object or archive field. */
internal class PrivateBadgePng private constructor(private val bytes:ByteArray,val width:Int,val height:Int){
    private val digest=MessageDigest.getInstance("SHA-256").digest(bytes)
    val byteCount get()=bytes.size
    val dataUrl:String by lazy { "data:image/png;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP) }
    fun originalBytes()=bytes.copyOf()
    override fun equals(other:Any?)=other is PrivateBadgePng&&digest.contentEquals(other.digest)
    override fun hashCode()=digest.contentHashCode()
    override fun toString()="PrivateBadgePng"
    companion object{
        const val MAX_BYTES=256*1024
        const val MAX_DIMENSION=1024
        fun read(input:InputStream):PrivateBadgePng{
            val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true){
                val n=input.read(buffer);if(n<0)break;if(n==0)continue
                require(out.size()+n<=MAX_BYTES)
                out.write(buffer,0,n)
            }
            return decode(out.toByteArray())
        }
        fun decode(raw:ByteArray):PrivateBadgePng{
            require(raw.size in 45..MAX_BYTES)
            val input=DataInputStream(ByteArrayInputStream(raw))
            val signature=ByteArray(8).also{input.readFully(it)}
            require(signature.contentEquals(byteArrayOf(0x89.toByte(),80,78,71,13,10,26,10)))
            var width=0;var height=0;var chunks=0;var ended=false;var idat=false
            while(input.available()>0&&!ended){
                val count=input.readInt();require(count>=0&&count<=input.available()-8)
                val type=ByteArray(4).also{input.readFully(it)}
                val name=type.toString(Charsets.US_ASCII)
                require(name.matches(Regex("[A-Za-z]{4}"))&&name !in setOf("acTL","fcTL","fdAT"))
                val data=ByteArray(count).also{input.readFully(it)}
                val expected=input.readInt().toLong() and 0xffffffffL
                require(CRC32().apply{update(type);update(data)}.value==expected)
                if(chunks==0){
                    require(name=="IHDR"&&count==13)
                    val header=DataInputStream(ByteArrayInputStream(data))
                    width=header.readInt();height=header.readInt()
                    require(width in 1..MAX_DIMENSION&&height in 1..MAX_DIMENSION)
                }else require(name!="IHDR")
                if(name=="IDAT")idat=true
                if(name=="IEND"){require(count==0&&idat);ended=true}
                chunks++
            }
            require(ended&&input.available()==0)
            val options=BitmapFactory.Options().apply{inPreferredConfig=Bitmap.Config.ARGB_8888;inScaled=false}
            val bitmap=requireNotNull(BitmapFactory.decodeByteArray(raw,0,raw.size,options))
            try{
                require(bitmap.width==width&&bitmap.height==height&&bitmap.hasAlpha())
                val row=IntArray(width);var transparent=false;var visible=false
                for(y in 0 until height){
                    bitmap.getPixels(row,0,width,0,y,width,1)
                    transparent=transparent||row.any{(it ushr 24)<255}
                    visible=visible||row.any{(it ushr 24)>0}
                    if(transparent&&visible)break
                }
                require(transparent&&visible)
            }finally{bitmap.recycle()}
            return PrivateBadgePng(raw.copyOf(),width,height)
        }
    }
}
internal data class PrivateBadge(val png:PrivateBadgePng,val size:Int=100,val y:Int=0){
    init{require(size in 30..200&&y in -100..100)}
}

/** Outside the canonical household, export, FileProvider and backup roots.
 * Online login has no stable account ID, so never infer a new session's owner. */
internal class PrivateBadgeStore private constructor(private val root:File,private val scope:String?,private val current:()->String?){
    val available get()=scope!=null&&scope==current()
    private fun target():AtomicFile{
        check(available);check(root.isDirectory||root.mkdirs())
        val key=hash(requireNotNull(scope))
        return AtomicFile(File(root,key))
    }
    fun read():Map<String,PrivateBadge> = synchronized(lock){
        if(!available)return@synchronized emptyMap()
        readFile(target())
    }
    private fun readFile(file:AtomicFile):Map<String,PrivateBadge>{
        val bytes=try{file.openRead().use{input->
            val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=MAX_FILE);out.write(buffer,0,n)}
            out.toByteArray()
        }}catch(_:FileNotFoundException){return emptyMap()}
        val stream=DataInputStream(ByteArrayInputStream(bytes))
        require(stream.readInt()==MAGIC)
        val count=stream.readInt();require(count in 0..MAX_ENTRIES)
        val result=linkedMapOf<String,PrivateBadge>();var total=0
        repeat(count){
            val id=stream.readUTF();require(validId.matches(id)&&id !in result)
            val size=stream.readInt();val y=stream.readInt();val len=stream.readInt()
            require(len in 45..PrivateBadgePng.MAX_BYTES&&len<=stream.available())
            total+=len;require(total<=MAX_TOTAL)
            val png=PrivateBadgePng.decode(ByteArray(len).also{stream.readFully(it)})
            result[id]=PrivateBadge(png,size,y)
        }
        require(stream.available()==0)
        return result.toMap()
    }
    fun save(expected:Map<String,PrivateBadge>,next:Map<String,PrivateBadge>)=synchronized(lock){
        val file=target()
        require(readFile(file)==expected)
        require(next.size<=MAX_ENTRIES&&next.values.sumOf{it.png.byteCount.toLong()}<=MAX_TOTAL)
        val bytes=ByteArrayOutputStream().also{out->
            DataOutputStream(out).use{s->
                s.writeInt(MAGIC);s.writeInt(next.size)
                for((id,badge) in next.toSortedMap()){
                    require(validId.matches(id));s.writeUTF(id);s.writeInt(badge.size);s.writeInt(badge.y)
                    val raw=badge.png.originalBytes();s.writeInt(raw.size);s.write(raw)
                }
            }
        }.toByteArray()
        require(bytes.size<=MAX_FILE&&available)
        val output=file.startWrite()
        try{output.write(bytes);check(available);file.finishWrite(output)}
        catch(e:Exception){file.failWrite(output);throw e}
        check(file.readFully().contentEquals(bytes))
        changeVersion.incrementAndGet()
    }
    companion object{
        private const val MAGIC=0x50424731
        const val MAX_TOTAL=4*1024*1024
        const val MAX_ENTRIES=1024
        private const val MAX_FILE=MAX_TOTAL+256*1024
        private val validId=Regex("[A-Za-z0-9_-]{1,100}")
        private val lock=Any()
        internal val changeVersion=java.util.concurrent.atomic.AtomicLong()
        private fun hash(value:String)=MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
        private fun productionScope(context:Context):String?{
            if(NativeWorkspace.isLocal)return "local-workspace-v1"
            val session=AndroidKeystoreAuthStore(context).load()?.takeUnless{it.isExpired()}?:return null
            return "session-v1:"+hash(session.cookieHeader)
        }
        fun production(context:Context):PrivateBadgeStore{
            val app=context.applicationContext
            return scoped(app){productionScope(app)}
        }
        internal fun scoped(context:Context,current:()->String?):PrivateBadgeStore=
            PrivateBadgeStore(File(context.noBackupFilesDir,"rest-home-private-png-v1"),current(),current)
        fun select(context:Context,uri:Uri):PrivateBadgePng{
            require(uri.scheme=="content")
            return requireNotNull(context.contentResolver.openInputStream(uri)).use{PrivateBadgePng.read(it)}
        }
    }
}
