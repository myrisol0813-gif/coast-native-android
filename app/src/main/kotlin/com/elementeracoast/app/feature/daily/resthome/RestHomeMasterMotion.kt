package com.elementeracoast.app.feature.daily.resthome

/** Samples the source-locked CSS root motion, never an invented pose curve.
 * Native SVG validation stays unchanged; only finite numeric transforms are
 * materialized into each transient actor raster. Other tracks remain static. */
internal object RestHomeMasterMotion {
    private data class Part(val name:String,val args:List<Double>)
    private val function=Regex("""([A-Za-z]+)\(([^)]*)\)""")
    private fun parts(value:String):List<Part>{
        if(value=="none"||value.isBlank())return emptyList()
        val matches=function.findAll(value).toList()
        require(function.replace(value,"").isBlank())
        return matches.map{m->
            val name=m.groupValues[1]
            val args=m.groupValues[2].trim().split(Regex("""[,\s]+""")).map{it.removeSuffix("px").removeSuffix("deg").toDouble().also{v->require(v.isFinite())}}
            require(name in setOf("translateX","translateY","translate","scale","rotate")&&args.size in 1..2)
            when(name){
                "translate"->Part(name,listOf(args[0],args.getOrElse(1){0.0}))
                "scale"->Part(name,listOf(args[0],args.getOrElse(1){args[0]}))
                else->{require(args.size==1);Part(name,args)}
            }
        }.also{require(it.map{p->p.name}.distinct().size==it.size)}
    }
    private fun interpolate(from:String,to:String,t:Double):String{
        val a=parts(from);val b=parts(to)
        // Missing functions take their identity value at that keyframe.
        // Master roots use the same operation order with optional translation.
        val order=if(a.size>=b.size)a.map{it.name}.toMutableList()else b.map{it.name}.toMutableList()
        for(n in (a+b).map{it.name})if(n !in order)order.add(n)
        if(order.isEmpty())return "none"
        return order.joinToString(" "){name->
            val first=a.firstOrNull{it.name==name};val last=b.firstOrNull{it.name==name}
            val count=(first?:requireNotNull(last)).args.size
            val identity=List(count){if(name=="scale")1.0 else 0.0}
            val x=first?.args?:identity;val y=last?.args?:identity
            name+"("+x.indices.joinToString(","){i->(x[i]+(y[i]-x[i])*t).toString()}+")"
        }
    }
    private fun ease(t:Double,timing:String):Double{
        if(timing=="linear")return t
        val (x1,y1,x2,y2)=when(timing){
            "ease-in-out"->listOf(.42,0.0,.58,1.0)
            "ease-in"->listOf(.42,0.0,1.0,1.0)
            "ease-out"->listOf(0.0,0.0,.58,1.0)
            else->listOf(.25,.1,.25,1.0)
        }
        fun cubic(u:Double,a:Double,b:Double)=3*(1-u)*(1-u)*u*a+3*(1-u)*u*u*b+u*u*u
        var lo=0.0;var hi=1.0
        repeat(18){val m=(lo+hi)/2;if(cubic(m,x1,x2)<t)lo=m else hi=m}
        return cubic((lo+hi)/2,y1,y2)
    }
    fun sample(css:String,animation:String?,base:String?,millis:Int):String?{
        require(millis in 0..3000)
        val words=animation?.trim()?.split(Regex("""\s+"""))?:return null
        val name=words.firstOrNull()?.takeUnless{it=="none"}?:return null
        val duration=words.drop(1).firstOrNull{it.endsWith("s")}?.removeSuffix("s")?.toDoubleOrNull()?.times(1000)?:return null
        require(duration>0&&duration.isFinite())
        val timing=words.firstOrNull{it in setOf("linear","ease","ease-in","ease-out","ease-in-out")}?:"ease"
        val keyframe=Regex("""@keyframes\s+"""+Regex.escape(name)+"""\s*\{((?:[^{}]|\{[^{}]*\})*)\}""").find(css)?:return null
        val values=sortedMapOf<Double,String>()
        for(frame in Regex("""([^{}]+)\{([^{}]*)\}""").findAll(keyframe.groupValues[1])){
            val value=Regex("""(?:^|;)\s*transform\s*:\s*([^;]+)""").find(frame.groupValues[2])?.groupValues?.get(1)?.trim()?:continue
            for(raw in frame.groupValues[1].split(',')){
                val at=when(val label=raw.trim()){"from"->0.0;"to"->1.0;else->label.removeSuffix("%").toDouble()/100}
                require(at in 0.0..1.0);values[at]=value
            }
        }
        if(values.isEmpty())return null
        values.putIfAbsent(0.0,base?:"none");values.putIfAbsent(1.0,base?:"none")
        val t=(millis%duration)/duration
        val left=values.entries.last{it.key<=t};val right=values.entries.first{it.key>=t}
        if(left.key==right.key)return left.value
        return interpolate(left.value,right.value,ease((t-left.key)/(right.key-left.key),timing))
    }
}
