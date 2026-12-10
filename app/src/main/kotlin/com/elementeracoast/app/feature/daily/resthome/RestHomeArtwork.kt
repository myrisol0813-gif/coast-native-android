package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.core.model.RestHomeMasterCatalog
import kotlinx.serialization.json.*
import java.security.MessageDigest

/** The installed originals are byte-verified against the approved source lock. */
internal class RestHomeArtwork(context:Context){
    private val assets=context.applicationContext.assets
    val privateBadgeStore=PrivateBadgeStore.production(context)
    @Volatile private var privateBadges=runCatching{privateBadgeStore.read()}.getOrDefault(emptyMap())
    @Volatile private var badgeVersion=PrivateBadgeStore.changeVersion.get()
    fun privateBadgesSnapshot()=privateBadges
    fun privateBadge(a:RestHomeContract.Appearance):PrivateBadge?=privateBadges[a.id]?.takeIf{privateBadgeStore.available}
    fun reloadPrivateBadges(){
        val version=PrivateBadgeStore.changeVersion.get()
        if(version!=badgeVersion){
            privateBadges=privateBadgeStore.read();badgeVersion=version
        }
    }
    private val root="rest-home/masters/"
    private val lock=Json.parseToJsonElement(assets.open(root+"source-lock.json").bufferedReader().use{it.readText()}).jsonObject
    init{require(lock.getValue("source_commit").jsonPrimitive.content==RestHomeMasterCatalog.VERSION)}
    private val hashes=lock.getValue("files").jsonObject
    fun source(path:String):String{
        val expected=hashes.getValue(path).jsonPrimitive.content
        val raw=assets.open(root+path).use{it.readBytes()}
        val md=MessageDigest.getInstance("SHA-1")
        md.update("blob ${raw.size}\u0000".toByteArray())
        md.update(raw)
        require(md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==expected){"母版校验失败。"}
        return raw.decodeToString()
    }
    private fun checkedBytes(path:String,expected:String):ByteArray{
        val raw=assets.open(path).use{it.readBytes()}
        val md=MessageDigest.getInstance("SHA-1")
        md.update("blob ${raw.size}\u0000".toByteArray());md.update(raw)
        require(md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==expected){"互动母版校验失败。"}
        return raw
    }
    private val interactionManifest by lazy{
        Json.parseToJsonElement(checkedBytes("rest-home/interaction/manifest.json","4639b50c7362cb58b475d5df69d67b2a32ff7530").decodeToString()).jsonObject
    }
    fun interaction(key:String):String{
        val m=interactionManifest
        val path=m.getValue("assets").jsonObject.getValue(key).jsonPrimitive.content
        val hash=m.getValue("gitBlobSha").jsonObject.getValue(key).jsonPrimitive.content
        return checkedBytes("rest-home/interaction/"+path,hash).decodeToString()
    }
    val loaded=RestHomeMasterCatalog.load(::source)
    fun document(path:String)=loaded.documents[path]?:Json.parseToJsonElement(source(path)).jsonObject
    val catalog get()=loaded.catalog
    val bodies=document("creatures/index.json").getValue("bodies").jsonArray.map{it.jsonObject}.associateBy{it.str("id")}
    val definitions=document("creatures/appearance.json").getValue("bodies").jsonObject
    val accessories=document("accessories/index.json")
    val propCatalog by lazy{document("props/mounts.json")}
    private val rooms=catalog.rooms.keys.associateWith{document("rooms/$it.json")}
    private val furniture=(rooms.values+listOf(document("extras/afternoon.json"),document("extras/stationery.json"))).flatMap{it.getValue("assets").jsonArray.map{a->a.jsonObject}}.associateBy{it.str("id")}
    data class PaintLayer(val id:String,val part:String,val path:String,val x:Double,val y:Double,val width:Double,val height:Double,
        val mirror:Boolean=false,val actor:RestHomeContract.Actor?=null,val assetId:String?=null,val colors:Map<String,String> = emptyMap(),val instanceId:String?=null)
    data class PaintPlan(val room:String,val width:Double,val height:Double,val layers:List<PaintLayer>)
    fun defaultInstances(room:String)=loaded.layouts.getValue(room)
    fun plan(room:String,household:RestHomeContract.Household?,modelPresent:Boolean=true,layout:List<RestHomeContract.Instance>?=null,humanAnchor:Pair<String,String>?=null,modelAnchor:Pair<String,String>?=null):PaintPlan{
        val scene=RestHomeContract.scene(catalog,room,layout?:loaded.layouts.getValue(room),household,humanAnchor,modelAnchor)
        val meta=rooms.getValue(room)
        val layers=buildList{
            add(PaintLayer("environment","whole",meta.str("environment"),0.0,0.0,scene.width,scene.height))
            for(layer in scene.layers){
                val actor=layer.actor
                if(actor?.role=="model"&&!modelPresent)continue
                if(actor!=null)add(PaintLayer(actor.id,"whole",bodies.getValue(actor.appearance.bodyId).str("file"),actor.x,actor.y,layer.width,layer.height,actor=actor,instanceId=layer.instance.id))
                else add(PaintLayer(layer.instance.id,layer.part,furniture.getValue(layer.instance.assetId).str("file"),
                    layer.instance.x,layer.instance.y,layer.width,layer.height,layer.instance.mirror,assetId=layer.instance.assetId,colors=layer.instance.colors))
            }
            meta["overlay"]?.jsonPrimitive?.contentOrNull?.let{add(PaintLayer("overlay","whole",it,0.0,0.0,scene.width,scene.height))}
        }
        return PaintPlan(room,scene.width,scene.height,layers)
    }
    fun paint(layer:PaintLayer,privateBadge:PrivateBadge?=null):String{
        val actor=layer.actor?:return if(layer.assetId!=null&&layer.colors.isNotEmpty())RestFurniture.color(source(layer.path),catalog.furniture.getValue(layer.assetId),layer.colors)else source(layer.path)
        return paintAppearance(actor.appearance,actor.pose,privateBadge=privateBadge)
    }
    fun namedAppearance(bodyId:String,id:String,name:String):RestHomeContract.Appearance{
        val def=definitions.getValue(bodyId).jsonObject
        return RestHomeContract.validate(catalog,RestHomeContract.Appearance(id,name,bodyId,catalog.version,
            def.str("defaultPalette"),def["defaultVariant"]?.jsonPrimitive?.contentOrNull))
    }
    fun paintAppearance(a:RestHomeContract.Appearance,pose:String,propId:String?=null,motionMillis:Int?=null,privateBadge:PrivateBadge?=null):String{
        val body=bodies.getValue(a.bodyId)
        val prop=propId?.let{id->propCatalog.getValue("props").jsonArray.map{it.jsonObject}.single{it.str("id")==id}}
        val mount=if(prop==null)null else propCatalog.getValue("mounts").jsonObject.getValue(a.bodyId) as? JsonObject
        return RestHomeCreaturePainter.paint(source(body.str("file")),body,definitions.getValue(a.bodyId).jsonObject,accessories,
            // Imported legacy online badge metadata is retained, but this
            // Native installation never draws a packaged brand glyph.
            RestHomeContract.validate(catalog,a).copy(badge="none"),pose,prop,mount,prop?.let{source(it.str("file"))},motionMillis,privateBadge)
    }
}
internal fun JsonObject.str(key:String)=getValue(key).jsonPrimitive.content
internal fun JsonObject.num(key:String)=getValue(key).jsonPrimitive.double
