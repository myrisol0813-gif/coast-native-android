package com.elementeracoast.app.feature.daily.resthome

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Exact primitive backend for a deliberately closed subset of static SVG.
 * This is a capability dispatch, not a fallback after resvg has failed:
 * all unrecognized geometry, effects, opacity, transforms or attributes
 * use the full resvg 0.50.0 backend. No authored attributes are ignored.
 */
internal object StaticCircleScene {
    data class Dot(val cx:Double,val cy:Double,val r:Double,val color:Int)
    data class Plan(val x:Double,val y:Double,val scale:Double,val width:Int,val height:Int,val dots:List<Dot>){
        fun draw():Bitmap{
            val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.FILL}
            canvas.scale(scale.toFloat(),scale.toFloat())
            canvas.translate(-x.toFloat(),-y.toFloat())
            val path=Path()
            for(dot in dots){
                paint.color=dot.color
                path.reset()
                path.addCircle(dot.cx.toFloat(),dot.cy.toFloat(),dot.r.toFloat(),Path.Direction.CW)
                canvas.drawPath(path,paint)
            }
            return bitmap
        }
    }
    fun read(doc:Document,width:Int,height:Int):Plan?{
        val root=doc.documentElement
        val ns="http://www.w3.org/2000/svg"
        if(root.localName!="svg"||root.namespaceURI!=ns||width !in 1..2048||height !in 1..2048)return null
        fun attributes(e:Element,allowed:Set<String>):Boolean=(0 until e.attributes.length).all{
            val a=e.attributes.item(it)
            (a.nodeName=="xmlns"&&a.nodeValue==ns) ||
                (a.namespaceURI.isNullOrEmpty()&&a.nodeName in allowed)
        }
        if(!attributes(root,setOf("id","class","viewBox","width","height","fill")))return null
        val box=root.getAttribute("viewBox").trim().split(Regex("[,\\s]+")).map{it.toDoubleOrNull()?:return null}
        if(box.size!=4||box.any{!it.isFinite()}||box[2]<=0||box[3]<=0)return null
        if(root.getAttribute("width")!=width.toString()||root.getAttribute("height")!=height.toString())return null
        val sx=width/box[2];val sy=height/box[3]
        // Exact aspect-ratio match only; meet/slice and clipping stay in resvg.
        if(kotlin.math.abs(sx-sy)>1e-9||!sx.isFinite()||sx<=0)return null
        fun color(e:Element,inherited:Int):Int?{
            if(!e.hasAttribute("fill"))return inherited
            val value=e.getAttribute("fill")
            if(!Regex("#[0-9A-Fa-f]{6}").matches(value))return null
            return Color.parseColor(value)
        }
        val dots=mutableListOf<Dot>()
        fun visit(e:Element,inherited:Int):Boolean{
            if(e.namespaceURI!=ns||!e.prefix.isNullOrEmpty())return false
            val fill=color(e,inherited)?:return false
            when(e.localName){
                "svg"->if(e!==root)return false
                "g"->if(!attributes(e,setOf("id","class","fill")))return false
                "circle"->{
                    if(!attributes(e,setOf("id","class","fill","cx","cy","r")))return false
                    fun number(key:String):Double?=e.getAttribute(key).toDoubleOrNull()?.takeIf{it.isFinite()}
                    val cx=number("cx")?:return false
                    val cy=number("cy")?:return false
                    val r=number("r")?:return false
                    // Do not silently clip or approximate out-of-view geometry.
                    if(r<=0||cx-r<box[0]||cy-r<box[1]||cx+r>box[0]+box[2]||cy+r>box[1]+box[3])return false
                    if(dots.size>=256)return false
                    dots.add(Dot(cx,cy,r,fill))
                }
                else->return false
            }
            for(i in 0 until e.childNodes.length){
                val child=e.childNodes.item(i)
                when(child.nodeType){
                    Node.ELEMENT_NODE->if(e.localName=="circle"||!visit(child as Element,fill))return false
                    Node.TEXT_NODE,Node.CDATA_SECTION_NODE->if(!child.nodeValue.orEmpty().isBlank())return false
                    Node.COMMENT_NODE->Unit
                    else->return false
                }
            }
            return true
        }
        if(!visit(root,Color.BLACK)||dots.isEmpty())return null
        return Plan(box[0],box[1],sx,width,height,dots.toList())
    }
}
