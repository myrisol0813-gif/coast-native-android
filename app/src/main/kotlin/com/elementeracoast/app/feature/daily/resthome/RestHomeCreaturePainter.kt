package com.elementeracoast.app.feature.daily.resthome

import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.serialization.json.*
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.floor

/** Static pose counterpart of the approved workshop creature painter.
 * Original assets are never rewritten on disk. Brand badge paths are excluded
 * from the public Native candidate pending distribution permission. */
internal class RestHomeBadgeUnavailable:IllegalArgumentException("REST_HOME_BADGE_UNAVAILABLE")

internal object RestHomeCreaturePainter {
    private const val NS="http://www.w3.org/2000/svg"
    private fun parse(raw:String):Document {
        require(!Regex("<!DOCTYPE|<!ENTITY|@import",RegexOption.IGNORE_CASE).containsMatchIn(raw))
        return DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true;isExpandEntityReferences=false}
            .newDocumentBuilder().parse(ByteArrayInputStream(raw.encodeToByteArray()))
    }
    private fun elements(e:Element):List<Element> = listOf(e)+(0 until e.childNodes.length).mapNotNull{e.childNodes.item(it) as? Element}.flatMap(::elements)
    private fun fmt(v:Double)=if(v==v.toLong().toDouble())v.toLong().toString() else v.toString()
    private fun group(doc:Document,parent:Element,before:Element?,attrs:Map<String,String>):Element=
        doc.createElementNS(NS,"g").also{g->attrs.forEach{(k,v)->g.setAttribute(k,v)};parent.insertBefore(g,before?.takeIf{it.parentNode===parent})}
    private fun markup(doc:Document,parent:Element,raw:String){
        val parsed=parse("<svg xmlns=\"$NS\">$raw</svg>")
        for(n in (0 until parsed.documentElement.childNodes.length).mapNotNull{parsed.documentElement.childNodes.item(it) as? Element}){
            require(elements(n).all{it.localName in setOf("g","path","rect","circle","ellipse","line","polygon","polyline")})
            parent.appendChild(doc.importNode(n,true))
        }
    }
    private val upright=doubleArrayOf(104.0,123.0,82.0,111.0,76.0,69.0,81.0,42.0,85.0,24.0,94.0,30.0,104.0,39.0,121.0,53.0,134.0,70.0,143.0,91.0,146.0,115.0,127.0,132.0,104.0,123.0)
    private val floppy=doubleArrayOf(104.0,123.0,79.0,119.0,63.0,109.0,57.0,100.0,48.0,84.0,62.0,70.0,85.0,73.0,109.0,75.0,128.0,84.0,143.0,91.0,146.0,115.0,127.0,132.0,104.0,123.0)
    private val inUp=doubleArrayOf(96.0,78.0,88.0,61.0,91.0,46.0,95.0,43.0,104.0,45.0,115.0,62.0,123.0,76.0,108.0,73.0,102.0,82.0)
    private val inDown=doubleArrayOf(86.0,101.0,74.0,97.0,65.0,90.0,66.0,85.0,77.0,79.0,100.0,88.0,113.0,92.0,100.0,98.0,92.0,106.0)
    private fun blend(a:DoubleArray,b:DoubleArray,t:Double)=a.indices.map{fmt(floor((a[it]+(b[it]-a[it])*t)*10+.5)/10)}
    private fun earPath(p:List<String>,outer:Boolean):String=if(outer)"M"+p.take(2).joinToString(" ")+"C"+p.subList(2,8).joinToString(" ")+"C"+p.subList(8,14).joinToString(" ")+"C"+p.subList(14,20).joinToString(" ")+"C"+p.subList(20,26).joinToString(" ")+"Z"
        else "M"+p.take(2).joinToString(" ")+"C"+p.subList(2,8).joinToString(" ")+"C"+p.subList(8,14).joinToString(" ")+"Q"+p.subList(14,18).joinToString(" ")+"Z"
    private fun shade(value:String,target:String)="#"+listOf(1,3,5).joinToString(""){i->
        (value.substring(i,i+2).toInt(16)+target.substring(i,i+2).toInt(16)-"#555269".substring(i,i+2).toInt(16)).coerceIn(0,255).toString(16).padStart(2,'0')
    }
    /** Use the sitting keyframe actually declared by the immutable master.
     * NativeRaster retains the original transform-origin when resolving this
     * inline transform; no animation CSS or source asset is changed. */
    private fun freezeSittingPose(svg:Element,pet:Element){
        val css=elements(svg).filter{it.localName=="style"}.joinToString("\n"){it.textContent}
        val rules=Regex("""\.sit\s+#pet\s*\{([^{}]*)\}""").findAll(css).toList()
        require(rules.size==1&&pet.getAttribute("id")=="pet"){"missing master sit rule"}
        val declaration=rules.single().groupValues[1]
        if(Regex("""(?:^|;)\s*transform\s*:""").containsMatchIn(declaration))return
        val name=requireNotNull(Regex("""(?:^|;)\s*animation\s*:\s*(sit|seated)\b""").find(declaration)){"missing master sit animation"}.groupValues[1]
        val frames=Regex("""@keyframes\s+(sit|seated)\s*\{((?:[^{}]|\{[^{}]*\})*)\}""").findAll(css).filter{it.groupValues[1]==name}.toList()
        require(frames.size==1){"missing master sit keyframes"}
        val values=Regex("""([^{}]+)\{([^{}]*)\}""").findAll(frames.single().groupValues[2]).mapNotNull{frame->
            Regex("""(?:^|;)\s*transform\s*:\s*([^;]+)""").find(frame.groupValues[2])?.let{
                frame.groupValues[1].split(',').map(String::trim) to it.groupValues[1].trim()
            }
        }.toList()
        val pose=values.firstOrNull{"0%" in it.first||"from" in it.first}
            ?:values.singleOrNull()?.takeIf{it.first==listOf("50%")}
        val transform=requireNotNull(pose){"missing representative master sit keyframe"}.second
        require(Regex("""scale\(\s*[0-9.]+\s*,\s*[0-9.]+\s*\)""").matches(transform)){"unsupported master sit keyframe"}
        pet.setAttribute("style",pet.getAttribute("style").trimEnd(';')+";transform:"+transform)
    }
    fun paint(raw:String,body:JsonObject,def:JsonObject,accessories:JsonObject,a:RestHomeContract.Appearance,action:String,prop:JsonObject?=null,mount:JsonObject?=null,propSource:String?=null,motionMillis:Int?=null,privateBadge:PrivateBadge?=null):String{
        require(body.str("id")==a.bodyId&&action in setOf("idle","cling","cheer","sad","sit","sleep"))
        if(a.badge!="none"&&privateBadge==null)throw RestHomeBadgeUnavailable()
        val doc=parse(raw);val svg=doc.documentElement;require(svg.localName=="svg"&&svg.namespaceURI==NS)
        val all=elements(svg)
        fun byId(id:String)=all.firstOrNull{it.getAttribute("id")==id}
        val cfg=body.getValue("config").jsonObject;val kind=cfg.str("kind")
        val scene=requireNotNull(byId("scene"))
        val palette=def.getValue("palettes").jsonObject.getValue(a.palette).jsonObject.mapValues{it.value.jsonPrimitive.content}+a.colors
        val slots=def.getValue("slots").jsonObject
        val variables=linkedMapOf<String,String>();val literal=linkedMapOf<String,String>()
        for((k,v) in palette){
            val slot=slots[k]?.jsonObject?:continue
            when(slot.str("kind")){
                "variable"->variables["--$k"]=v
                "literal"->literal[slot.str("base").lowercase()]=v
                else->error("unsupported color slot")
            }
        }
        for(e in all)for(attr in listOf("fill","stroke","stop-color"))literal[e.getAttribute(attr).lowercase()]?.let{e.setAttribute(attr,it)}
        scene.setAttribute("class",if(kind=="snake")action+(if(a.hat)" withHat" else "")+(if(a.tongue)"" else " noTongue") else "$action ${a.palette}"+(a.variant?.let{" $it"}?:""))
        if(a.bodyId=="wolf"){
            for((k,v) in listOf("eyeSad" to shade(palette.getValue("eye"),"#66627b"),"eyeCling" to shade(palette.getValue("eye"),"#65647f"),"eyeLine" to shade(palette.getValue("eye"),"#77738d"),"mouthSad" to shade(palette.getValue("mouth"),"#77738d")))variables["--$k"]=v
            val t=when(action){"sad"->.65;"sleep"->.8;"cling"->.35;"cheer"->0.0;else->.05}
            byId("outerEar")?.setAttribute("d",earPath(blend(upright,floppy,t),true));byId("innerEar")?.setAttribute("d",earPath(blend(inUp,inDown,t),false))
        }
        if(kind=="snake"){
            if(!a.horn)byId("face")?.let{f->(0 until f.childNodes.length).mapNotNull{f.childNodes.item(it) as? Element}.firstOrNull()?.setAttribute("display","none")}
            byId("giftAnchor")?.setAttribute("display",if(action=="sleep")"none" else "inline")
            if(action!="sleep"){
                val (baseX,baseY)=when(action){"cheer"->0.0 to -6.0;"sad"->4.0 to 17.0;"sit"->2.0 to 10.0;else->0.0 to 0.0}
                // Same approved workshop tail phase/amplitudes as Web creature-paint.
                val (ax,ay,speed)=when(action){"idle"->Triple(2.0,3.0,1.0);"cling"->Triple(5.0,7.0,2.0);"cheer"->Triple(4.0,5.0,5.0);"sad"->Triple(0.0,2.0,1.0);else->Triple(0.0,0.0,1.0)}
                val wave=motionMillis?.let{kotlin.math.sin(it/1000.0*.055*60*speed)}?:0.0
                val x=baseX+ax*wave;val y=baseY+ay*wave
                byId("bodyShape")?.setAttribute("d","M160 43C106.75 43 89 78 89 113C89 139 103 151 123 154C114 171 115 194 136 210C161 229 207 220 230 196C${245+x} 181 ${251+x} ${161+y} ${244+x} ${157+y}Q${240+x} ${154+y} ${235+x*.65} ${165+y*.7}C${223+x*.45} ${190+y*.18} 188 188 197 154C217 151 231 139 231 113C231 78 213.25 43 160 43Z")
                byId("bellyShape")?.setAttribute("d","M126 146Q160 153 188 146C178 177 186 198 213 197C${231+.3*x} ${196+.18*y} ${243.656+.48*x} ${181.576+.65*y} ${246.416+.6768*x} ${168.136+.896*y}C${244.76+.64*x} ${176.2+.64*y} ${239+.4*x} 187 230 196C207 220 161 229 136 210C115 194 114 171 123 154Z")
                byId("giftAnchor")?.setAttribute("transform","translate(${244+x} ${157+y})")
            }
        }
        if(a.bodyId=="lion"&&!a.maneStreaks)byId("goldStreaks")?.setAttribute("display","none")
        if(!a.hat)byId("hat")?.let{it.setAttribute("style",it.getAttribute("style")+";display:none!important")}
        scene.setAttribute("style",scene.getAttribute("style").trimEnd(';')+";"+variables.entries.joinToString(";"){it.key+":"+it.value})
        val pet=requireNotNull(byId(cfg.str("pet")));val head=requireNotNull(byId(cfg.str("head")))
        if(a.glasses!="none"){
            val g=group(doc,head,byId("hat"),mapOf("data-audit-mount" to "glasses","transform" to "translate(${cfg.num("x")} ${cfg.num("y")}) scale(${cfg["gs"]?.jsonPrimitive?.double?:1.0})","color" to a.glassesColor,"stroke" to a.glassesColor,"stroke-width" to "2.7","stroke-linecap" to "round","fill" to "none"))
            markup(doc,g,accessories.getValue("glasses").jsonObject.str(a.glasses))
        }
        if(a.neck!="none"){
            require(def.getValue("neck").jsonPrimitive.boolean)
            var parent=pet;var before=if(head.parentNode===pet)head else head.parentNode as? Element
            var anchor=cfg.getValue("neck").jsonArray
            if(kind=="penguin")before=byId("neckMount")
            if(kind=="bird"){parent=requireNotNull(byId(if(action=="sleep")"sleepBody" else "standingBody"));before=if(action=="sleep")null else byId("wingL");if(action=="sleep")anchor=cfg.getValue("sleepN").jsonArray}
            if(kind=="snake"&&a.neck=="scarf"){parent=pet;before=head;anchor=cfg.getValue(if(action=="sleep")"scarfSleepN" else "scarfNeck").jsonArray}
            else if(kind=="snake"&&action=="sleep"){parent=head;before=byId("eyes");anchor=cfg.getValue("sleepN").jsonArray}
            val (x,y,w,sz)=anchor.map{it.jsonPrimitive.double}
            val attrs=linkedMapOf("fill" to a.neckColor,"data-audit-mount" to "neck")
            val acc=accessories.getValue("neck").jsonObject.getValue(a.neck)
            val neckMarkup=if(a.neck!="scarf"){attrs["transform"]="translate($x $y) scale($sz)";acc.jsonPrimitive.content}
                else if(kind=="penguin"){
                    attrs["transform"]="translate($x $y) scale($sz)";attrs["color"]=a.neckColor
                    val paths=Regex("<path\\b[^>]*?/>").findAll(acc.jsonObject.str("body")).map{it.value}.toList();require(paths.size==3)
                    val ww=fmt(w)
                    val band=paths[0].replace("43",ww).replace("/>"," stroke=\"currentColor\" stroke-width=\"4\" stroke-linejoin=\"round\"/>")
                    paths[1]+paths[2].replace("M-43 -1Q0 13 43 -1","")+band+paths[2].replace("M6 29L23 32","").replace("43",ww)
                }else if(kind=="quad"&&def["hasBodyClip"]?.jsonPrimitive?.boolean==true)acc.jsonObject.str("quadClipped")
                else{
                    attrs["transform"]="translate($x $y) scale($sz)"
                    if(kind=="snake")acc.jsonObject.str("snake")
                    else "<path d=\"M${-w} -10Q0 4 $w -10L$w 7Q0 20 ${-w} 7Z\"/><path d=\"M8 7L26 8L22 38L4 35Z\"/><path d=\"M${-w} -1Q0 13 $w -1M6 29L23 32\" fill=\"none\" stroke=\"#fff8e8\" stroke-width=\"3\" opacity=\".6\"/>"
                }
            if(kind=="snake"&&a.neck=="scarf"&&action!="sleep"){
                val clipped=group(doc,parent,before,mapOf("clip-path" to "url(#bodyClip)"));markup(doc,group(doc,clipped,null,attrs),neckMarkup)
            }else markup(doc,group(doc,parent,before,attrs),neckMarkup)
        }
        if(privateBadge!=null){
            // Keep the original mount hierarchy, and use a generated empty
            // group. The typed PNG is attached only after SVG validation.
            val sleep=action=="sleep"
            var parent=pet;var before:Element?=null
            var anchor=cfg.getValue("badge").jsonArray.map{it.jsonPrimitive.double}
            if(a.badgePlace=="head"){
                parent=head;before=byId("hat")
                anchor=when{
                    kind=="penguin"->cfg.getValue("headBadge").jsonArray.map{it.jsonPrimitive.double}
                    a.bodyId=="stoatA"->listOf(178.0,102.0,1.6)
                    kind=="snake"->listOf(160.0,67.0,.62)
                    kind=="bird"->listOf(160.0,65.0,.62)
                    kind=="stoat"->listOf(160.0,87.0,.58)
                    else->listOf(160.0,89.0,.65)
                }
            }else if(kind=="bird"){
                parent=requireNotNull(byId(if(sleep)"sleepBody" else "standingBody"))
                before=if(sleep)null else byId("wingL")
                if(sleep)anchor=cfg.getValue("sleepB").jsonArray.map{it.jsonPrimitive.double}
            }else if(kind=="snake"){
                parent=if(sleep)head else pet;before=if(sleep)byId("eyes") else head
                if(sleep)anchor=cfg.getValue("sleepB").jsonArray.map{it.jsonPrimitive.double}
            }else before=byId("hands")
            val (x,y,scale)=anchor
            group(doc,parent,before,mapOf("data-private-png-mount" to "1","transform" to ("translate("+x+" "+(y+privateBadge.y)+") scale("+(scale*privateBadge.size/100)+")")))
        }
        if(prop!=null&&mount!=null&&action!="sleep"){
            val grip=prop.getValue("grip").jsonArray.map{it.jsonPrimitive.double}
            val parent:Element
            val xy:List<Double>
            if(mount.str("kind")=="tail"){parent=requireNotNull(byId("giftAnchor"));xy=listOf(0.0,0.0)}
            else if(action=="cheer"){parent=requireNotNull(byId("pawR"));xy=mount.getValue("raised").jsonArray.map{it.jsonPrimitive.double}}
            else{parent=requireNotNull(byId("hands"));xy=mount.getValue("normal").jsonArray.map{it.jsonPrimitive.double}}
            val sourceDoc=parse(requireNotNull(propSource));val root=sourceDoc.documentElement
            require(root.localName=="svg"&&root.namespaceURI==NS)
            require(elements(root).all{it.localName in setOf("svg","g","path","rect","circle","ellipse","line","polygon","polyline")})
            for(el in elements(root))for(i in 0 until el.attributes.length){
                val attr=el.attributes.item(i)
                require(!attr.nodeName.startsWith("on",true)&&attr.localName !in setOf("href","src"))
            }
            val g=group(doc,parent,null,mapOf("data-audit-mount" to "prop","transform" to "translate(${xy[0]} ${xy[1]}) scale(${mount.num("scale")}) translate(${-grip[0]} ${-grip[1]})"))
            for(child in (0 until root.childNodes.length).mapNotNull{root.childNodes.item(it) as? Element})g.appendChild(doc.importNode(child,true))
        }
        if(action=="sit"&&motionMillis==null)freezeSittingPose(svg,requireNotNull(byId("pet")))
        // All other motion is frozen by NativeRaster; the sitting silhouette
        // retains the representative authored keyframe.
        return StringWriter().also{TransformerFactory.newInstance().newTransformer().transform(DOMSource(doc),StreamResult(it))}.toString()
    }
}
