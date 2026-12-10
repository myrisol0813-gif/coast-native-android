package com.elementeracoast.app.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int

/**
 * Presentation identity is independent of runtime model, conversation, events
 * and rest cycles. The private master catalogue is injected, never embedded
 * in the public product source. No storage or model call is made here.
 */
internal object RestHomeContract {
    const val DOCUMENT_BYTES=1700000
    private val wireJson=Json{encodeDefaults=true;explicitNulls=true;ignoreUnknownKeys=false}
    val roles=linkedSetOf("model","human")
    private val stableId=Regex("[A-Za-z0-9_-]{1,100}")
    private val hex=Regex("#[0-9a-fA-F]{6}")
    data class Body(val palettes:Set<String>,val variants:Set<String> = emptySet(),val slots:Set<String> = emptySet(),val neck:Boolean=false,val viewWidth:Double?=null,val viewHeight:Double?=null)
    data class Anchor(val id:String,val x:Double,val y:Double,val action:String="idle",val scale:Double=1.0)
    data class Furniture(val width:Double,val height:Double,val front:Boolean=false,val anchors:List<Anchor> = emptyList(),val name:String="",val colorSlots:Map<String,Map<String,String>> = emptyMap())
    data class Room(val width:Double,val height:Double)
    data class Catalog(val version:String,val bodies:Map<String,Body>,val furniture:Map<String,Furniture>,val rooms:Map<String,Room>)
    @Serializable data class Appearance(
        val id:String,val name:String,val bodyId:String,val assetVersion:String,val palette:String,
        val variant:String?=null,val colors:Map<String,String> = emptyMap(),
        val glasses:String="none",val neck:String="none",val glassesColor:String="#b69b65",val neckColor:String="#768ba6",
        val horn:Boolean=true,val hat:Boolean=true,val tongue:Boolean=true,val maneStreaks:Boolean=true,
        val badge:String="none",val badgeMode:String="original",val badgePlace:String="chest",val badgeColor:String="#caa05f",
        val badgeX:Double=0.0,val badgeY:Double=0.0,val badgeSize:Double=100.0
    )
    @Serializable data class Household(val version:Int=1,val revision:Int=1,val appearances:List<Appearance>,
        val bindings:Map<String,String>,val humanEnabled:Boolean=false)
    sealed interface Edit {
        data class Put(val appearance:Appearance):Edit
        data class Copy(val sourceId:String,val newId:String,val name:String):Edit
        data class Bind(val role:String,val appearanceId:String):Edit
        data class Delete(val id:String,val replacements:Map<String,String> = emptyMap()):Edit
        data class HumanEnabled(val value:Boolean):Edit
    }
    fun validate(catalog:Catalog,a:Appearance):Appearance {
        val body=requireNotNull(catalog.bodies[a.bodyId]){"缺少动物母版"}
        require(a.assetVersion==catalog.version&&stableId.matches(a.id)&&a.name.isNotBlank()&&a.name.length<=120)
        require(a.palette in body.palettes&&(if(body.variants.isEmpty())a.variant==null else a.variant in body.variants))
        require(a.colors.all{(key,value)->key in body.slots&&hex.matches(value)})
        require(a.glasses in setOf("none","round","square","sun","mono")&&a.neck in setOf("none","tie","bow","scarf")&&(body.neck||a.neck=="none"))
        require(listOf(a.glassesColor,a.neckColor,a.badgeColor).all(hex::matches))
        require(a.badge in setOf("none","gpt","claude","deepseek","gemini","grok")&&a.badgeMode in setOf("original","custom")&&a.badgePlace in setOf("head","chest"))
        require(a.badgeX in -100.0..100.0&&a.badgeY in -100.0..100.0&&a.badgeSize in 30.0..200.0)
        return a.copy(colors=a.colors.mapValues{it.value.lowercase()},glassesColor=a.glassesColor.lowercase(),neckColor=a.neckColor.lowercase(),badgeColor=a.badgeColor.lowercase())
    }
    fun validate(catalog:Catalog,doc:Household):Household {
        require(doc.version==1&&doc.revision in 1 until Int.MAX_VALUE&&doc.bindings.keys==roles)
        val normalized=doc.appearances.map{validate(catalog,it)}
        require(normalized.map{it.id}.toSet().size==normalized.size&&doc.bindings.values.all{id->normalized.any{it.id==id}})
        val result=doc.copy(appearances=normalized,bindings=roles.associateWith{doc.bindings.getValue(it)})
        require(wireJson.encodeToString(Household.serializer(),result).encodeToByteArray().size<=DOCUMENT_BYTES){"形象库超过 1,700,000 UTF-8 字节。"}
        return result
    }
    fun encode(catalog:Catalog,doc:Household)=wireJson.encodeToString(Household.serializer(),validate(catalog,doc))
    fun decode(catalog:Catalog,raw:String)=validate(catalog,wireJson.decodeFromString(Household.serializer(),raw))
    /** Only an acknowledged successful response can establish an empty or saved baseline. */
    fun decodeReceipt(catalog:Catalog,response:JsonObject):Household? {
        require(response["ok"]==JsonPrimitive(true)){"形象库读取或保存未确认。"}
        val rev=response.getValue("revision").jsonPrimitive
        require(!rev.isString)
        val revision=rev.int
        require(revision>=0)
        val value=response.getValue("household")
        require((value==JsonNull)==(revision==0))
        return if(value==JsonNull)null else decode(catalog,value.toString()).also{require(it.revision==revision)}
    }
    fun initial(catalog:Catalog,model:Appearance,human:Appearance)=validate(catalog,
        Household(appearances=listOf(model,human),bindings=mapOf("model" to model.id,"human" to human.id)))
    fun apply(catalog:Catalog,doc:Household,expectedRevision:Int,edit:Edit):Household {
        val current=validate(catalog,doc)
        require(current.revision==expectedRevision){"形象已更新"}
        val next=when(edit){
            is Edit.Put->{
                val a=validate(catalog,edit.appearance)
                current.copy(appearances=if(current.appearances.any{it.id==a.id})current.appearances.map{if(it.id==a.id)a else it}else current.appearances+a)
            }
            is Edit.Copy->{
                val source=current.appearances.single{it.id==edit.sourceId}
                require(current.appearances.none{it.id==edit.newId}){"形象 ID 已存在"}
                current.copy(appearances=current.appearances+source.copy(id=edit.newId,name=edit.name))
            }
            is Edit.Bind->{
                require(edit.role in roles&&current.appearances.any{it.id==edit.appearanceId})
                current.copy(bindings=current.bindings+(edit.role to edit.appearanceId))
            }
            is Edit.Delete->{
                require(current.appearances.any{it.id==edit.id})
                val affected=current.bindings.filterValues{it==edit.id}.keys
                require(edit.replacements.keys==affected&&edit.replacements.values.all{id->id!=edit.id&&current.appearances.any{it.id==id}}){"已绑定形象需要明确替代"}
                current.copy(appearances=current.appearances.filterNot{it.id==edit.id},bindings=current.bindings+edit.replacements)
            }
            is Edit.HumanEnabled->current.copy(humanEnabled=edit.value)
        }
        return validate(catalog,next.copy(revision=current.revision+1))
    }
    @Serializable data class Instance(val id:String,val assetId:String,val assetVersion:String,val x:Double,val y:Double,
        val scale:Double=1.0,val mirror:Boolean=false,val visible:Boolean=true,val colors:Map<String,String> = emptyMap(),val association:String?=null,val targetId:String?=null)
    data class WorldAnchor(val id:String,val x:Double,val y:Double,val action:String="idle",val scale:Double=1.0)
    data class Actor(val role:String,val appearance:Appearance,val anchorId:String,val pose:String,val x:Double,val y:Double) {
        val id:String get()="actor:$role"
    }
    data class Layer(val instance:Instance,val part:String,val width:Double,val height:Double,val anchors:List<WorldAnchor>,val actor:Actor?=null)
    data class Scene(val roomId:String,val width:Double,val height:Double,val layers:List<Layer>)
    fun scene(catalog:Catalog,roomId:String,instances:List<Instance>,household:Household?=null,humanAnchor:Pair<String,String>?=null,modelAnchor:Pair<String,String>?=null):Scene {
        val room=requireNotNull(catalog.rooms[roomId]);require(room.width.isFinite()&&room.height.isFinite()&&room.width>0&&room.height>0)
        val ids=mutableSetOf<String>()
        val layers=instances.flatMap{i->
            val a=requireNotNull(catalog.furniture[i.assetId]){"缺少家具母版"}
            require(i.assetVersion==catalog.version&&i.id.isNotEmpty()&&i.id.length<=160&&ids.add(i.id))
            require(i.x.isFinite()&&i.y.isFinite()&&i.scale.isFinite()&&i.scale>0&&a.width.isFinite()&&a.height.isFinite()&&a.width>0&&a.height>0)
            if(!i.visible)emptyList()else {
                val w=a.width*i.scale;val h=a.height*i.scale
                require(w.isFinite()&&h.isFinite())
                val anchors=a.anchors.map{p->
                    val x=i.x+(if(i.mirror)a.width-p.x else p.x)*i.scale
                    val y=i.y+p.y*i.scale
                    require(x.isFinite()&&y.isFinite()&&p.scale.isFinite()&&p.scale>0);WorldAnchor(p.id,x,y,p.action,p.scale)
                }
                (if(a.front)listOf("back","front")else listOf("whole")).map{Layer(i,it,w,h,anchors)}
            }
        }
        if(household==null)return Scene(roomId,room.width,room.height,layers)
        val doc=validate(catalog,household)
        // Match the approved workshop presentation, not a rest cycle or event.
        val prefer=when(roomId){
            "living"->listOf("living-nest","living-sofa")
            "study"->listOf("study-chair","study-cushion")
            "bedroom"->listOf("bedroom-bed","bedroom-nest")
            else->emptyList()
        }
        val slots=layers.filter{it.part!="front"}.flatMap{layer->layer.anchors.map{layer to it}}
            .sortedBy{(layer,_)->prefer.indexOf(layer.instance.assetId).takeIf{it>=0}?:100}.toMutableList()
        val occupants=mutableMapOf<String,MutableList<Layer>>()
        for(role in roles){
            if(role=="human"&&!doc.humanEnabled)continue
            if(slots.isEmpty())break
            val selection=if(role=="human")humanAnchor else modelAnchor
            val chosen=if(selection!=null)slots.indexOfFirst{(l,a)->l.instance.id==selection.first&&a.id==selection.second} else -1
            val (layer,anchor)=slots.removeAt(if(chosen>=0)chosen else 0)
            val appearance=doc.appearances.single{it.id==doc.bindings.getValue(role)}
            val body=catalog.bodies.getValue(appearance.bodyId)
            val vw=requireNotNull(body.viewWidth);val vh=requireNotNull(body.viewHeight)
            require(vw.isFinite()&&vh.isFinite()&&vw>0&&vh>0)
            val h=118.0*anchor.scale*layer.instance.scale;val w=h*vw/vh
            val x=anchor.x-w/2;val y=anchor.y-h*.84
            require(listOf(w,h,x,y).all{it.isFinite()})
            val actor=Actor(role,appearance,anchor.id,anchor.action,x,y)
            occupants.getOrPut(layer.instance.id){mutableListOf()}.add(Layer(layer.instance,"actor",w,h,emptyList(),actor))
        }
        val paint=layers.flatMap{layer->if(layer.part=="front")listOf(layer)else listOf(layer)+occupants[layer.instance.id].orEmpty()}
        return Scene(roomId,room.width,room.height,paint)
    }
}
