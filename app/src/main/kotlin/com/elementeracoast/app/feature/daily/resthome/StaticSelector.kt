package com.elementeracoast.app.feature.daily.resthome

import org.w3c.dom.Element
import org.w3c.dom.Node

/** Parse each approved selector once per stylesheet, not once per element/rule
 * or ancestor comparison. Keep the previous matcher grammar and traversal. */
internal class StaticSelector private constructor(private val pieces:List<Part>){
    private data class Part(val tag:String?,val id:String?,val classes:List<String>){
        fun matches(e:Element):Boolean{
            if(tag!=null&&e.localName!=tag)return false
            if(id!=null&&e.getAttribute("id")!=id)return false
            if(classes.isEmpty())return true
            val actual=e.getAttribute("class").split(whitespace)
            return classes.all{it in actual}
        }
    }
    val partCount:Int get()=pieces.size
    fun matches(e:Element):Boolean{
        if(!pieces.first().matches(e))return false
        var p:Node?=e.parentNode
        for(i in 1 until pieces.size){
            val piece=pieces[i]
            while(p is Element&&!piece.matches(p))p=p.parentNode
            if(p !is Element)return false
            p=p.parentNode
        }
        return true
    }
    companion object{
        private val whitespace=Regex("\\s+")
        private val tag=Regex("^[A-Za-z][A-Za-z0-9-]*")
        private val id=Regex("#([A-Za-z0-9_-]+)")
        private val cls=Regex("\\.([A-Za-z0-9_-]+)")
        fun compile(s:String):StaticSelector=StaticSelector(s.split(whitespace).asReversed().map{piece->
            Part(tag.find(piece)?.value,id.find(piece)?.groupValues?.get(1),cls.findAll(piece).map{it.groupValues[1]}.toList())
        })
    }
}
