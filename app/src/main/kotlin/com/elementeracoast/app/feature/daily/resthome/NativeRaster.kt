package com.elementeracoast.app.feature.daily.resthome

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Static rendering of source-locked rest-home masters. Unsupported SVG features fail explicitly. */
internal object NativeRaster {
    init { System.loadLibrary("coast_original_art") }
    private external fun renderPng(input:ByteArray,width:Int,height:Int,engine:Int):ByteArray
    external fun lastPanicSite():String
    const val CANDIDATE=50
    fun safeSite():String=lastPanicSite().takeIf{Regex("[A-Za-z0-9_./:-]{1,190}").matches(it)}?:"none"
    // All phase durations are monotonic nanoseconds; no source or user data is logged.
    private external fun lastRenderTimings():LongArray?
    data class Timings(val prepare:Long=0,val primitive:Long=0,val serialize:Long=0,val jni:Long=0,
        val decode:Long=0,val validate:Long=0,val fonts:Long=0,val parse:Long=0,val raster:Long=0,val encode:Long=0){
        operator fun plus(t:Timings)=Timings(prepare+t.prepare,primitive+t.primitive,serialize+t.serialize,jni+t.jni,
            decode+t.decode,validate+t.validate,fonts+t.fonts,parse+t.parse,raster+t.raster,encode+t.encode)
        fun summary():String="prepareMs="+prepare/1e6+";primitiveMs="+primitive/1e6+";serializeMs="+serialize/1e6+
            ";jniMs="+jni/1e6+";decodeMs="+decode/1e6+";nativeValidateMs="+validate/1e6+";nativeFontsMs="+fonts/1e6+
            ";nativeParseMs="+parse/1e6+";nativeRasterMs="+raster/1e6+";nativeEncodeMs="+encode/1e6
    }
    data class Rendered(val bitmap:Bitmap,val backend:String,val timings:Timings=Timings())
    private fun checkedDocument(source:String,part:String,width:Int,height:Int,filters:Boolean):Document =
        try{prepareDocument(source,part,width,height,filters)}
        catch(e:Exception){throw IllegalArgumentException("PREPARE_"+e.javaClass.simpleName)}
    private fun resvg(doc:Document,width:Int,height:Int,prior:Timings=Timings()):Rendered{
        val t0=SystemClock.elapsedRealtimeNanos()
        val input=serializeSvg(doc).encodeToByteArray()
        val t1=SystemClock.elapsedRealtimeNanos()
        val png=renderPng(input,width,height,CANDIDATE)
        val t2=SystemClock.elapsedRealtimeNanos()
        val phases=requireNotNull(lastRenderTimings()){"NATIVE_TIMING_CONTRACT"}
        require(phases.size==5&&phases.all{it>=0}){"NATIVE_TIMING_CONTRACT"}
        val bitmap=requireNotNull(BitmapFactory.decodeByteArray(png,0,png.size)){"ANDROID_PNG_DECODE"}
        val t3=SystemClock.elapsedRealtimeNanos()
        return Rendered(bitmap,"resvg-0.50.0",prior+Timings(serialize=t1-t0,jni=t2-t1,decode=t3-t2,
            validate=phases[0],fonts=phases[1],parse=phases[2],raster=phases[3],encode=phases[4]))
    }
    fun drawDetailed(source:String,part:String,width:Int,height:Int,filters:Boolean=true):Rendered{
        val start=SystemClock.elapsedRealtimeNanos()
        val doc=checkedDocument(source,part,width,height,filters)
        val prepared=SystemClock.elapsedRealtimeNanos()
        val primitive=StaticCircleScene.read(doc,width,height)
        return if(primitive!=null){
            val bitmap=primitive.draw()
            Rendered(bitmap,"android-skia-circle",Timings(prepare=prepared-start,primitive=SystemClock.elapsedRealtimeNanos()-prepared))
        }else resvg(doc,width,height,Timings(prepare=prepared-start,primitive=SystemClock.elapsedRealtimeNanos()-prepared))
    }
    fun draw(source:String,part:String,width:Int,height:Int,filters:Boolean=true):Bitmap =
        drawDetailed(source,part,width,height,filters).bitmap
    fun resvgControl(source:String,part:String,width:Int,height:Int):Bitmap =
        resvg(checkedDocument(source,part,width,height,true),width,height).bitmap
    fun circlePlan(source:String,part:String,width:Int,height:Int):StaticCircleScene.Plan? =
        StaticCircleScene.read(checkedDocument(source,part,width,height,true),width,height)
    private fun elements(n:Element):List<Element> = listOf(n)+(0 until n.childNodes.length)
        .mapNotNull{n.childNodes.item(it) as? Element}.flatMap(::elements)
    private fun declarations(css:String):Map<String,String> = css.split(';').mapNotNull { raw ->
        if(raw.isBlank())null else raw.substringBefore(':').trim() to raw.substringAfter(':').trim()
    }.toMap()
    private data class Rule(val selector:String,val props:Map<String,String>,val weight:Int,val order:Int)
    private fun rules(css:String):List<Rule> {
        val out=mutableListOf<Rule>()
        val s=css.replace(Regex("/\\*[\\s\\S]*?\\*/"),"")
        var start=0
        while(start<s.length){
            val open=s.indexOf('{',start)
            if(open<0){require(s.substring(start).isBlank());break}
            val selector=s.substring(start,open).trim()
            var depth=1;var end=open+1
            while(end<s.length&&depth>0){when(s[end]){'{'->depth++;'}'->depth--};end++}
            require(depth==0)
            val body=s.substring(open+1,end-1);start=end
            if(selector.startsWith("@")){
                require(selector.startsWith("@keyframes")||selector.startsWith("@media(prefers-reduced-motion"))
                continue
            }
            val props=declarations(body)
            for(sel in selector.split(',').map{it.trim()}){
                require(Regex("[A-Za-z0-9_#.*\\- ]+").matches(sel)){"unsupported master selector"}
                val weight=sel.count{it=='#'}*100+sel.count{it=='.'}*10+sel.split(Regex("\\s+")).count{it.first().isLetter()}
                out.add(Rule(sel,props,weight,out.size))
            }
        }
        return out
    }
    private fun matchesSingle(e:Element,s:String):Boolean {
        val tag=Regex("^[A-Za-z][A-Za-z0-9-]*").find(s)?.value
        if(tag!=null&&e.localName!=tag)return false
        val id=Regex("#([A-Za-z0-9_-]+)").find(s)?.groupValues?.get(1)
        if(id!=null&&e.getAttribute("id")!=id)return false
        val classes=e.getAttribute("class").split(Regex("\\s+"))
        return Regex("\\.([A-Za-z0-9_-]+)").findAll(s).all{it.groupValues[1] in classes}
    }
    private fun matches(e:Element,sel:String):Boolean {
        val pieces=sel.split(Regex("\\s+")).asReversed()
        if(!matchesSingle(e,pieces.first()))return false
        var p:Node?=e.parentNode
        for(piece in pieces.drop(1)){
            while(p is Element&&!matchesSingle(p,piece))p=p.parentNode
            if(p !is Element)return false
            p=p.parentNode
        }
        return true
    }
    private fun transform(value:String,origin:String):String {
        if(value=="none")return ""
        val pattern=Regex("([A-Za-z]+)\\(([^)]*)\\)")
        val funcs=pattern.findAll(value).toList()
        require(funcs.isNotEmpty()&&pattern.replace(value,"").isBlank())
        fun numbers(s:String)=s.trim().split(Regex("[,\\s]+")).map{it.removeSuffix("px").removeSuffix("deg").toDouble().also{v->require(v.isFinite())}}
        val xy=if(origin.isBlank())listOf(0.0,0.0)else numbers(origin)
        require(xy.size==2)
        val body=funcs.joinToString(" "){m->
            val a=numbers(m.groupValues[2])
            when(m.groupValues[1]){
                "translateX"->{require(a.size==1);"translate("+a[0]+" 0)"}
                "translateY"->{require(a.size==1);"translate(0 "+a[0]+")"}
                "translate","scale"->{require(a.size in 1..2);m.groupValues[1]+"("+a.joinToString(" ")+")"}
                "rotate"->{require(a.size==1);"rotate("+a[0]+")"}
                else->error("unsupported master transform")
            }
        }
        return "translate("+xy[0]+" "+xy[1]+") "+body+" translate("+(-xy[0])+" "+(-xy[1])+")"
    }
    fun prepare(source:String,part:String,width:Int,height:Int,filters:Boolean=true):String =
        serializeSvg(prepareDocument(source,part,width,height,filters))

    private fun prepareDocument(source:String,part:String,width:Int,height:Int,filters:Boolean):Document {
        require(source.length<=512000&&width in 1..2048&&height in 1..2048)
        require(!Regex("<!DOCTYPE|<!ENTITY|@import",RegexOption.IGNORE_CASE).containsMatchIn(source))
        require(Regex("url\\(([^)]+)\\)",RegexOption.IGNORE_CASE).findAll(source).all{it.groupValues[1].trim().trim('"','\'').startsWith("#")})
        val factory=DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true;isExpandEntityReferences=false}
        val builder=factory.newDocumentBuilder()
        builder.setErrorHandler(object:DefaultHandler(){
            override fun error(e:SAXParseException){throw e}
            override fun fatalError(e:SAXParseException){throw e}
        })
        val doc=builder.parse(ByteArrayInputStream(source.encodeToByteArray()))
        val svg=doc.documentElement
        require(svg.localName=="svg"&&svg.namespaceURI=="http://www.w3.org/2000/svg")
        for(e in elements(svg)){
            require(e.localName !in setOf("script","foreignObject","image","animate","animateTransform","animateMotion","set"))
            for(i in 0 until e.attributes.length){
                val a=e.attributes.item(i);require(!a.nodeName.startsWith("on",true))
                if(a.localName in setOf("href","src"))require(a.nodeValue.startsWith("#"))
            }
        }
        require(part in setOf("whole","back","front"))
        if(part!="whole"){
            val parts=elements(svg).filter{it.hasAttribute("data-part")}
            require(parts.any{it.getAttribute("data-part")==part})
            parts.filter{it.getAttribute("data-part")!=part}.forEach{it.parentNode.removeChild(it)}
        }
        val all=elements(svg)
        val sheet=all.filter{it.localName=="style"}
        val css=rules(sheet.joinToString("\n"){it.textContent})
        sheet.forEach{it.parentNode.removeChild(it)}
        val scene=all.firstOrNull{it.getAttribute("id")=="scene"}
        val palette=declarations(scene?.getAttribute("style").orEmpty()).filterKeys{it.startsWith("--")}
        fun resolve(v:String)=Regex("var\\((--[A-Za-z0-9_-]+)(?:,\\s*([^)]*))?\\)").replace(v){m->
            palette[m.groupValues[1]]?:m.groupValues[2].takeIf{it.isNotBlank()}?:error("unresolved master color slot")
        }
        for(e in elements(svg)){
            val static=linkedMapOf<String,String>()
            for(r in css.filter{matches(e,it.selector)}.sortedWith(compareBy<Rule>{it.weight}.thenBy{it.order}))static.putAll(r.props)
            static.putAll(declarations(e.getAttribute("style")).filterKeys{!it.startsWith("--")})
            for(i in 0 until e.attributes.length){val a=e.attributes.item(i);if("var(" in a.nodeValue)a.nodeValue=resolve(a.nodeValue)}
            val motion=static["transform"]?.removeSuffix("!important")?.trim()
            if(motion!=null){
                require(static["transform-box"]!="fill-box"){"active fill-box transform not supported"}
                e.setAttribute("transform",transform(motion,static["transform-origin"].orEmpty()))
            }
            for((k,value) in static){
                val v=resolve(value.removeSuffix("!important").trim())
                when {
                    k=="transform"||k=="transform-origin"||k=="transform-box"||k.startsWith("animation")||k.startsWith("transition")->Unit
                    k=="filter"->{if(filters)e.setAttribute(k,v)else e.removeAttribute(k)}
                    k in setOf("display","fill","stroke","opacity","color","stroke-width","stroke-linecap","stroke-linejoin")->e.setAttribute(k,v)
                    else->error("unsupported master static property: "+k)
                }
            }
            if(!filters)e.removeAttribute("filter")
            e.removeAttribute("style")
        }
        svg.setAttribute("width",width.toString());svg.setAttribute("height",height.toString())
        return doc
    }

    /** The approved subset has only SVG elements and local references. Emit the
     * validated DOM directly, retaining qualified attributes and namespaces,
     * without platform transformer namespace fixup or encoding declarations.
     * The source master and every drawing attribute remain unchanged. */
    private fun serializeSvg(doc:Document):String {
        val namespace="http://www.w3.org/2000/svg"
        val xmlns="http://www.w3.org/2000/xmlns/"
        val xml="http://www.w3.org/XML/1998/namespace"
        val xlink="http://www.w3.org/1999/xlink"
        val root=doc.documentElement
        require(root.nodeName=="svg"&&root.namespaceURI==namespace)
        val out=StringBuilder()
        fun escape(s:String,attribute:Boolean){
            for(c in s)when(c){
                '&'->out.append("&amp;")
                '<'->out.append("&lt;")
                '>'->out.append("&gt;")
                '"'->if(attribute)out.append("&quot;")else out.append(c)
                '\r'->out.append("&#13;")
                '\n'->if(attribute)out.append("&#10;")else out.append(c)
                '\t'->if(attribute)out.append("&#9;")else out.append(c)
                else->out.append(c)
            }
        }
        fun emit(e:Element){
            require(e.namespaceURI==namespace&&e.prefix.isNullOrEmpty()){"SVG_ELEMENT_NAMESPACE"}
            require(Regex("[A-Za-z_][A-Za-z0-9_.-]*").matches(e.nodeName))
            out.append('<').append(e.nodeName)
            // Declare SVG exactly once at the root. Any nested redundant SVG
            // declarations are semantically identical; xlink and xml prefixes
            // are explicitly supported. No foreign namespace is accepted.
            if(e===root)out.append(" xmlns=\"").append(namespace).append("\" xmlns:xlink=\"").append(xlink).append('"')
            for(i in 0 until e.attributes.length){
                val a=e.attributes.item(i);val name=a.nodeName
                if(name=="xmlns"){require(a.nodeValue==namespace);continue}
                if(name=="xmlns:xlink"){require(a.nodeValue==xlink);continue}
                if(name=="xmlns:xml"){require(a.nodeValue==xml);continue}
                require(a.namespaceURI!=xmlns&&
                    (a.namespaceURI.isNullOrEmpty()&&!name.contains(':')||
                     a.namespaceURI==xlink&&name.startsWith("xlink:")||
                     a.namespaceURI==xml&&name.startsWith("xml:"))){"SVG_ATTRIBUTE_NAMESPACE"}
                require(Regex("[A-Za-z_][A-Za-z0-9_.:-]*").matches(name))
                out.append(' ').append(name).append("=\"");escape(a.nodeValue,true);out.append('"')
            }
            out.append('>')
            for(i in 0 until e.childNodes.length){
                val child=e.childNodes.item(i)
                when(child.nodeType){
                    Node.ELEMENT_NODE->emit(child as Element)
                    Node.TEXT_NODE,Node.CDATA_SECTION_NODE->escape(child.nodeValue.orEmpty(),false)
                    Node.COMMENT_NODE->Unit // comments do not affect drawing
                    else->error("SVG_UNSUPPORTED_NODE")
                }
            }
            out.append("</").append(e.nodeName).append('>')
        }
        emit(root)
        return out.toString()
    }
}
