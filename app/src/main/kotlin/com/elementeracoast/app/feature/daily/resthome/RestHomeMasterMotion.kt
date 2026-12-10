package com.elementeracoast.app.feature.daily.resthome

/** Samples only the source-locked CSS transform and opacity keyframes.
 * No new timing curves, external references or SVG animation elements. */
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
            require(name in setOf("translateX","translateY","translate","scale","scaleY","rotate")&&args.size in 1..2)
            when(name){
                "translate"->Part(name,listOf(args[0],args.getOrElse(1){0.0}))
                "translateX"->{require(args.size==1);Part("translate",listOf(args[0],0.0))}
                "translateY"->{require(args.size==1);Part("translate",listOf(0.0,args[0]))}
                "scale"->Part(name,listOf(args[0],args.getOrElse(1){args[0]}))
                "scaleY"->{require(args.size==1);Part("scale",listOf(1.0,args[0]))}
                else->{require(args.size==1);Part(name,args)}
            }
        }.also{require(it.map{p->p.name}.distinct().size==it.size)}
    }
    private fun interpolate(from:String,to:String,t:Double):String{
        val a=parts(from);val b=parts(to)
        // Missing functions take their identity value at that keyframe.
        // Axis-specific CSS functions share their common translate/scale primitive.
        // Preserve the authored function order; do not apply a second translated axis after scale.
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
    data class Sample(val transform:String?,val opacity:Double?)
    class Tracks(css:String){
        private val frames=Regex("""@keyframes\s+([\w-]+)\s*\{((?:[^{}]|\{[^{}]*\})*)\}""").findAll(css)
            .associate{it.groupValues[1] to it.groupValues[2]}
        fun sample(animation:String?,delay:String?,baseTransform:String?,baseOpacity:String?,millis:Int):Sample?{
            require(millis in 0..3000)
            val words=animation?.trim()?.split(Regex("""\s+"""))?:return null
            val name=words.firstOrNull()?.takeUnless{it=="none"}?:return null
            fun time(s:String)=s.removeSuffix("s").toDouble()*1000
            val duration=words.drop(1).firstOrNull{it.endsWith("s")}?.let(::time)?:return null
            require(duration>0&&duration.isFinite())
            val elapsed=millis-(delay?.let(::time)?:0.0)
            if(elapsed<0)return null // default animation-fill-mode:none
            val direction=words.firstOrNull{it in setOf("normal","reverse","alternate","alternate-reverse")} ?:"normal"
            val iteration=kotlin.math.floor(elapsed/duration).toLong()
            val fraction=(elapsed%duration)/duration
            val reverse=direction=="reverse"||direction=="alternate"&&iteration%2L==1L||direction=="alternate-reverse"&&iteration%2L==0L
            val t=if(reverse)1-fraction else fraction
            val timing=words.firstOrNull{it in setOf("linear","ease","ease-in","ease-out","ease-in-out")} ?:"ease"
            val keyframe=requireNotNull(frames[name]){"missing master animation "+name}
            val transforms=sortedMapOf<Double,String>()
            val opacities=sortedMapOf<Double,String>()
            for(frame in Regex("""([^{}]+)\{([^{}]*)\}""").findAll(keyframe)){
                val properties=frame.groupValues[2].split(';').filter{it.isNotBlank()}.associate{it.substringBefore(':').trim() to it.substringAfter(':').trim()}
                require(properties.keys.all{it in setOf("transform","opacity")})
                for(raw in frame.groupValues[1].split(',')){
                    val at=when(val label=raw.trim()){"from"->0.0;"to"->1.0;else->label.removeSuffix("%").toDouble()/100}
                    require(at in 0.0..1.0)
                    properties["transform"]?.let{transforms[at]=it}
                    properties["opacity"]?.let{opacities[at]=it}
                }
            }
            fun value(values:java.util.SortedMap<Double,String>,base:String,blend:(String,String,Double)->String):String?{
                if(values.isEmpty())return null
                values.putIfAbsent(0.0,base);values.putIfAbsent(1.0,base)
                val left=values.entries.last{it.key<=t};val right=values.entries.first{it.key>=t}
                if(left.key==right.key)return left.value
                return blend(left.value,right.value,ease((t-left.key)/(right.key-left.key),timing))
            }
            fun opacity(s:String)=s.toDouble().also{require(it.isFinite()&&it in 0.0..1.0)}
            val transform=value(transforms,baseTransform?:"none",::interpolate)
            val alpha=value(opacities,baseOpacity?:"1"){a,b,f->(opacity(a)+(opacity(b)-opacity(a))*f).toString()}?.let(::opacity)
            return Sample(transform,alpha)
        }
    }
}
