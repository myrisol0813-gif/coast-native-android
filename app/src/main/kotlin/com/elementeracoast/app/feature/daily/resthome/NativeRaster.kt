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
    data class PrepareStats(val xml:Long=0,val validate:Long=0,val rules:Long=0,val match:Long=0,val apply:Long=0,
        val elements:Long=0,val selectors:Long=0,val selectorParts:Long=0,val matchChecks:Long=0){
        operator fun plus(s:PrepareStats)=PrepareStats(xml+s.xml,validate+s.validate,rules+s.rules,match+s.match,apply+s.apply,
            elements+s.elements,selectors+s.selectors,selectorParts+s.selectorParts,matchChecks+s.matchChecks)
        fun summary()="prepXmlMs="+xml/1e6+";prepValidateMs="+validate/1e6+";prepRulesMs="+rules/1e6+
            ";prepMatchMs="+match/1e6+";prepApplyMs="+apply/1e6+";prepElements="+elements+
            ";prepSelectors="+selectors+";prepSelectorParts="+selectorParts+";prepMatchChecks="+matchChecks
    }
    private class PrepareMeasure{
        var xml=0L;var validate=0L;var rules=0L;var match=0L;var apply=0L
        var elements=0L;var selectors=0L;var selectorParts=0L;var matchChecks=0L
        fun stats()=PrepareStats(xml,validate,rules,match,apply,elements,selectors,selectorParts,matchChecks)
    }
    data class Timings(val prepare:Long=0,val primitive:Long=0,val serialize:Long=0,val jni:Long=0,
        val decode:Long=0,val validate:Long=0,val fonts:Long=0,val parse:Long=0,val raster:Long=0,val encode:Long=0,val prep:PrepareStats=PrepareStats()){
        operator fun plus(t:Timings)=Timings(prepare+t.prepare,primitive+t.primitive,serialize+t.serialize,jni+t.jni,
            decode+t.decode,validate+t.validate,fonts+t.fonts,parse+t.parse,raster+t.raster,encode+t.encode,prep+t.prep)
        fun summary():String="prepareMs="+prepare/1e6+";primitiveMs="+primitive/1e6+";serializeMs="+serialize/1e6+
            ";jniMs="+jni/1e6+";decodeMs="+decode/1e6+";nativeValidateMs="+validate/1e6+";nativeFontsMs="+fonts/1e6+
            ";nativeParseMs="+parse/1e6+";nativeRasterMs="+raster/1e6+";nativeEncodeMs="+encode/1e6+";"+prep.summary()
    }
    data class Rendered(val bitmap:Bitmap,val backend:String,val timings:Timings=Timings())
    private fun checkedDocument(source:String,part:String,width:Int,height:Int,filters:Boolean,measure:PrepareMeasure=PrepareMeasure()):Document =
        try{prepareDocument(source,part,width,height,filters,measure)}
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
    fun drawDetailed(source:String,part:String,width:Int,height:Int,filters:Boolean=true,motionMillis:Int?=null,privateBadge:PrivateBadge?=null):Rendered{
        val start=SystemClock.elapsedRealtimeNanos()
        val measure=PrepareMeasure()
        val doc=if(motionMillis==null)checkedDocument(source,part,width,height,filters,measure)else prepareDocument(source,part,width,height,filters,measure,motionMillis)
        if(privateBadge!=null){
            // Input SVG still rejects all image elements and external hrefs.
            // Only a decoded, bounded PNG can populate this generated group.
            require(part=="whole")
            val mount=elements(doc.documentElement).single{it.getAttribute("data-private-png-mount")=="1"}
            require(mount.localName=="g"&&!mount.hasChildNodes())
            val png=privateBadge.png
            val ratio=32.0/maxOf(png.width,png.height)
            val w=png.width*ratio;val h=png.height*ratio
            val image=doc.createElementNS("http://www.w3.org/2000/svg","image")
            image.setAttribute("x",(-w/2).toString());image.setAttribute("y",(-h/2).toString())
            image.setAttribute("width",w.toString());image.setAttribute("height",h.toString())
            image.setAttributeNS("http://www.w3.org/1999/xlink","xlink:href",png.dataUrl)
            mount.appendChild(image)
        }
        val prepared=SystemClock.elapsedRealtimeNanos()
        val primitive=if(privateBadge==null)StaticCircleScene.read(doc,width,height)else null
        return if(primitive!=null){
            val bitmap=primitive.draw()
            Rendered(bitmap,"android-skia-circle",Timings(prepare=prepared-start,primitive=SystemClock.elapsedRealtimeNanos()-prepared,prep=measure.stats()))
        }else resvg(doc,width,height,Timings(prepare=prepared-start,primitive=SystemClock.elapsedRealtimeNanos()-prepared,prep=measure.stats()))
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
    private data class Rule(val selector:StaticSelector,val props:Map<String,String>,val weight:Int,val order:Int)
    private val cascadeOrder=compareBy<Rule>{it.weight}.thenBy{it.order}
    private val colorSlot=Regex("var\\((--[A-Za-z0-9_-]+)(?:,\\s*([^)]*))?\\)")
    private val svgName=Regex("[A-Za-z_][A-Za-z0-9_.-]*")
    private val attributeName=Regex("[A-Za-z_][A-Za-z0-9_.:-]*")
    private val staticProperties=setOf("display","fill","stroke","opacity","color","stroke-width","stroke-linecap","stroke-linejoin")
    private val forbiddenElements=setOf("script","foreignObject","image","animate","animateTransform","animateMotion","set")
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
                out.add(Rule(StaticSelector.compile(sel),props,weight,out.size))
            }
        }
        return out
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
                "scaleY"->{require(a.size==1);"scale(1 "+a[0]+")"}
                "translate","scale"->{require(a.size in 1..2);m.groupValues[1]+"("+a.joinToString(" ")+")"}
                "rotate"->{require(a.size==1);"rotate("+a[0]+")"}
                else->error("unsupported master transform")
            }
        }
        return "translate("+xy[0]+" "+xy[1]+") "+body+" translate("+(-xy[0])+" "+(-xy[1])+")"
    }
    /** Exact fill-box center for the authored eye groups: circles and
     * ellipses, including nested color groups. Reject unsupported geometry
     * rather than silently using a guessed pivot. CSS transform replaces
     * the group's presentation transform, just as in the original SVG. */
    private fun eyeOrigin(eye:Element):String{
        require(eye.getAttribute("id")=="eyes"&&eye.localName=="g")
        var left=Double.POSITIVE_INFINITY;var top=Double.POSITIVE_INFINITY
        var right=Double.NEGATIVE_INFINITY;var bottom=Double.NEGATIVE_INFINITY
        fun number(e:Element,k:String)=e.getAttribute(k).toDouble().also{require(it.isFinite())}
        for(e in elements(eye).drop(1)){
            require(!e.hasAttribute("transform"))
            if(e.localName=="g")continue
            require(e.localName in setOf("circle","ellipse"))
            val x=number(e,"cx");val y=number(e,"cy")
            val rx=number(e,if(e.localName=="circle")"r" else "rx")
            val ry=number(e,if(e.localName=="circle")"r" else "ry")
            require(rx>0&&ry>0)
            left=minOf(left,x-rx);right=maxOf(right,x+rx)
            top=minOf(top,y-ry);bottom=maxOf(bottom,y+ry)
        }
        require(left.isFinite()&&top.isFinite()&&right>left&&bottom>top)
        return "${(left+right)/2} ${(top+bottom)/2}"
    }
    fun prepare(source:String,part:String,width:Int,height:Int,filters:Boolean=true,motionMillis:Int?=null):String =
        serializeSvg(prepareDocument(source,part,width,height,filters,motionMillis=motionMillis))

    private fun prepareDocument(source:String,part:String,width:Int,height:Int,filters:Boolean,measure:PrepareMeasure=PrepareMeasure(),motionMillis:Int?=null):Document {
        val validationStart=SystemClock.elapsedRealtimeNanos()
        require(source.length<=512000&&width in 1..2048&&height in 1..2048)
        require(!Regex("<!DOCTYPE|<!ENTITY|@import",RegexOption.IGNORE_CASE).containsMatchIn(source))
        require(Regex("url\\(([^)]+)\\)",RegexOption.IGNORE_CASE).findAll(source).all{it.groupValues[1].trim().trim('"','\'').startsWith("#")})
        measure.validate+=SystemClock.elapsedRealtimeNanos()-validationStart
        val xmlStart=SystemClock.elapsedRealtimeNanos()
        val factory=DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true;isExpandEntityReferences=false}
        val builder=factory.newDocumentBuilder()
        builder.setErrorHandler(object:DefaultHandler(){
            override fun error(e:SAXParseException){throw e}
            override fun fatalError(e:SAXParseException){throw e}
        })
        val doc=builder.parse(ByteArrayInputStream(source.encodeToByteArray()))
        measure.xml=SystemClock.elapsedRealtimeNanos()-xmlStart
        val structureStart=SystemClock.elapsedRealtimeNanos()
        val svg=doc.documentElement
        require(svg.localName=="svg"&&svg.namespaceURI=="http://www.w3.org/2000/svg")
        for(e in elements(svg)){
            require(e.localName !in forbiddenElements)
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
        measure.validate+=SystemClock.elapsedRealtimeNanos()-structureStart
        val ruleStart=SystemClock.elapsedRealtimeNanos()
        val all=elements(svg)
        val sheet=all.filter{it.localName=="style"}
        // Cascade order is independent of the matched element. Sort once,
        // then preserve the exact same ordered subset and DOM traversal.
        val masterCss=sheet.joinToString("\n"){it.textContent}
        val css=rules(masterCss).sortedWith(cascadeOrder)
        val tracks=motionMillis?.let{RestHomeMasterMotion.Tracks(masterCss)}
        measure.selectors=css.size.toLong()
        measure.selectorParts=css.sumOf{it.selector.partCount}.toLong()
        sheet.forEach{it.parentNode.removeChild(it)}
        val scene=all.firstOrNull{it.getAttribute("id")=="scene"}
        val palette=declarations(scene?.getAttribute("style").orEmpty()).filterKeys{it.startsWith("--")}
        fun resolve(v:String)=colorSlot.replace(v){m->
            palette[m.groupValues[1]]?:m.groupValues[2].takeIf{it.isNotBlank()}?:error("unresolved master color slot")
        }
        measure.rules=SystemClock.elapsedRealtimeNanos()-ruleStart
        for(e in elements(svg)){
            measure.elements++
            val static=linkedMapOf<String,String>()
            val matchStart=SystemClock.elapsedRealtimeNanos()
            for(r in css)if(r.selector.matches(e))static.putAll(r.props)
            measure.match+=SystemClock.elapsedRealtimeNanos()-matchStart
            measure.matchChecks+=css.size.toLong()
            val applyStart=SystemClock.elapsedRealtimeNanos()
            static.putAll(declarations(e.getAttribute("style")).filterKeys{!it.startsWith("--")})
            for(i in 0 until e.attributes.length){val a=e.attributes.item(i);if("var(" in a.nodeValue)a.nodeValue=resolve(a.nodeValue)}
            val baseTransform=static["transform"]?.removeSuffix("!important")?.trim()
            val sampled=if(tracks!=null&&motionMillis!=null&&static["display"]!="none"&&e.getAttribute("display")!="none")
                tracks.sample(static["animation"],static["animation-delay"],baseTransform?:e.getAttribute("transform").takeIf{it.isNotBlank()},static["opacity"]?:e.getAttribute("opacity").takeIf{it.isNotBlank()},motionMillis) else null
            val motion=sampled?.transform?:baseTransform
            if(motion!=null){
                val origin=if(static["transform-box"]=="fill-box"){
                    require(static["transform-origin"]=="center");eyeOrigin(e)
                }else static["transform-origin"].orEmpty()
                e.setAttribute("transform",transform(motion,origin))
            }
            for((k,value) in static){
                val v=resolve(value.removeSuffix("!important").trim())
                when {
                    k=="transform"||k=="transform-origin"||k=="transform-box"||k.startsWith("animation")||k.startsWith("transition")->Unit
                    k=="filter"->{if(filters)e.setAttribute(k,v)else e.removeAttribute(k)}
                    k in staticProperties->e.setAttribute(k,v)
                    else->error("unsupported master static property: "+k)
                }
            }
            sampled?.opacity?.let{e.setAttribute("opacity",it.toString())}
            if(!filters)e.removeAttribute("filter")
            e.removeAttribute("style")
            measure.apply+=SystemClock.elapsedRealtimeNanos()-applyStart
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
            require(svgName.matches(e.nodeName))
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
                require(attributeName.matches(name))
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
