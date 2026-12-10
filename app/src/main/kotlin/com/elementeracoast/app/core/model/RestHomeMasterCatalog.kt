package com.elementeracoast.app.core.model

import kotlinx.serialization.json.*

/** Canonical metadata reader; consumes approved master JSON, not substitute art. */
internal object RestHomeMasterCatalog {
    const val VERSION="0cb061bd5f5a75b4e40a5bba2b4a1c9d680f1727"
    private val roomIds=listOf("living","study","bedroom")
    private fun JsonObject.str(key:String)=getValue(key).jsonPrimitive.content
    private fun JsonObject.num(key:String)=getValue(key).jsonPrimitive.double
    private fun JsonObject.flag(key:String)=getValue(key).jsonPrimitive.boolean
    data class Loaded(val catalog:RestHomeContract.Catalog,val layouts:Map<String,List<RestHomeContract.Instance>>,
        val documents:Map<String,JsonObject>)
    fun load(read:(String)->String):Loaded {
        // Fixed catalog files, including the approved prop mount metadata. Retain the same successfully
        // parsed and validated objects for the artwork consumer.
        val documents=linkedMapOf<String,JsonObject>()
        fun document(path:String)=documents.getOrPut(path){
            Json.parseToJsonElement(read(path)).jsonObject.also{require(it.getValue("version").jsonPrimitive.int==1)}
        }
        val index=document("creatures/index.json")
        val definitions=document("creatures/appearance.json").getValue("bodies").jsonObject
        val bodies=index.getValue("bodies").jsonArray.map{it.jsonObject}.associate{b->
            val id=b.str("id");val app=definitions.getValue(id).jsonObject
            val box=b.str("viewBox").trim().split(Regex("\\s+")).map{it.toDouble()}
            require(box.size==4&&box.all{it.isFinite()}&&box[2]>0&&box[3]>0)
            require(app.str("id")==id)
            id to RestHomeContract.Body(app.getValue("palettes").jsonObject.keys,
                app["variants"]?.jsonObject?.keys.orEmpty(),app.getValue("slots").jsonObject.keys,app.flag("neck"),box[2],box[3])
        }
        require(bodies.size==16&&definitions.keys==bodies.keys)
        val furniture=linkedMapOf<String,RestHomeContract.Furniture>()
        fun add(a:JsonObject){
            val box=(a["box"]?:a.getValue("viewBox")).jsonArray.map{it.jsonPrimitive.double}
            val anchors=a.getValue("anchors").jsonArray.map{it.jsonObject}.map{p->
                RestHomeContract.Anchor(p.str("id"),p.num("x"),p.num("y"),p.str("action"),p["scale"]?.jsonPrimitive?.double?:1.0)
            }
            require(box.size==4&&box.all{it.isFinite()}&&box[2]>0&&box[3]>0)
            require(anchors.map{it.id}.toSet().size==anchors.size)
            require(furniture.put(a.str("id"),RestHomeContract.Furniture(box[2],box[3],a.flag("hasFront"),anchors,a.str("name"),(a["colorSlots"] as? JsonObject)?.mapValues{(_,v)->v.jsonObject.mapValues{it.value.jsonPrimitive.content}}.orEmpty()))==null)
        }
        val rooms=linkedMapOf<String,RestHomeContract.Room>()
        val layouts=linkedMapOf<String,List<RestHomeContract.Instance>>()
        for(id in roomIds){
            val room=document("rooms/$id.json")
            require(room.str("id")==id)
            val assets=room.getValue("assets").jsonArray.map{it.jsonObject}.associateBy{it.str("id")}
            assets.values.forEach(::add)
            rooms[id]=RestHomeContract.Room(room.num("width"),room.num("height"))
            val order=room.getValue("order").jsonArray.map{it.jsonPrimitive.content}
            require(order.size==assets.size&&order.toSet()==assets.keys)
            layouts[id]=order.map{assetId->
                val p=assets.getValue(assetId).getValue("defaultPlacement").jsonObject
                RestHomeContract.Instance("$id:$assetId",assetId,VERSION,p.num("x"),p.num("y"),p.num("scale"),p.flag("mirror"),p.flag("visible"))
            }
        }
        for(path in listOf("extras/afternoon.json","extras/stationery.json"))
            document(path).getValue("assets").jsonArray.map{it.jsonObject}.forEach(::add)
        require(furniture.size==55)
        val props=document("props/mounts.json")
        require(props.getValue("mounts").jsonObject.keys==bodies.keys)
        require(props.getValue("props").jsonArray.map{it.jsonObject.str("id")}.toSet()==setOf("book","flower","cookie","tea","letter"))
        return Loaded(RestHomeContract.Catalog(VERSION,bodies,furniture,rooms),layouts,documents.toMap())
    }
}
