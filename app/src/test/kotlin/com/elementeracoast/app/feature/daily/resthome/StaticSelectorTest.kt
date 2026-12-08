package com.elementeracoast.app.feature.daily.resthome

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

class StaticSelectorTest{
    // Independent copy of the previous matching algorithm, test only.
    private fun oldSingle(e:Element,s:String):Boolean{
        val tag=Regex("^[A-Za-z][A-Za-z0-9-]*").find(s)?.value
        if(tag!=null&&e.localName!=tag)return false
        val id=Regex("#([A-Za-z0-9_-]+)").find(s)?.groupValues?.get(1)
        if(id!=null&&e.getAttribute("id")!=id)return false
        val classes=e.getAttribute("class").split(Regex("\\s+"))
        return Regex("\\.([A-Za-z0-9_-]+)").findAll(s).all{it.groupValues[1] in classes}
    }
    private fun oldMatch(e:Element,s:String):Boolean{
        val pieces=s.split(Regex("\\s+")).asReversed()
        if(!oldSingle(e,pieces.first()))return false
        var p:Node?=e.parentNode
        for(piece in pieces.drop(1)){
            while(p is Element&&!oldSingle(p,piece))p=p.parentNode
            if(p !is Element)return false
            p=p.parentNode
        }
        return true
    }
    @Test fun compiledMatchesPreviousSemantics(){
        val doc=DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true}.newDocumentBuilder().parse(
            """<svg xmlns="http://www.w3.org/2000/svg"><g id="scene" class="idle palette-a"><g class="head"><path id="eye" class="eye eye-line"/><path class="eye"/><circle class="dot"/></g><g class="head sleep"><path class="eye"/></g></g><g class="head"><path class="eye"/></g></svg>""".byteInputStream())
        val nodes=doc.getElementsByTagName("*")
        val selectors=listOf("*","svg","g","path","circle","path.eye","#scene","#eye",".eye",".eye.eye-line",
            "#scene.idle .head .eye","#scene .sleep path","g.head path.eye",".head .dot",
            ".missing","path#missing",".sleep .head",".head .head",".palette-a   .eye","svg #scene .head path")
        for(s in selectors){
            val compiled=StaticSelector.compile(s)
            for(i in 0 until nodes.length){
                val e=nodes.item(i) as Element
                assertEquals("selector="+s+" node="+i,oldMatch(e,s),compiled.matches(e))
            }
        }
    }
}
