package com.elementeracoast.app.core.model
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object RestFurniture {
    const val MODULE="rest_furniture"
    const val BYTES=1700000
    val rooms=listOf("living","study","bedroom")
    val associations=linkedMapOf("library" to "书房","vault" to "拾潮","excerpt" to "全局摘录","diary" to "日记","chat" to "聊天")
    private val json=Json{encodeDefaults=true;explicitNulls=true;ignoreUnknownKeys=false}
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Serializable data class Layout(val id:String,val revision:Int,val instances:List<RestHomeContract.Instance>,
        @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER) val name:String?=null)
    fun defaultName(room:String)=when(room){"living"->"客厅";"study"->"书房";"bedroom"->"卧室";else->error("无效房间")}
    fun displayName(room:String,layout:Layout?)=layout?.name?:defaultName(room)
    fun normalizeName(room:String,name:String?):String?{
        if(name==null)return null
        val clean=name.trim{it==' '||it=='\t'||it=='\r'||it=='\n'}
        require(clean.isNotEmpty()&&clean.length<=40&&clean.none{it.code<32||it.code==127}){"房间名称须为1–40字符，不含控制字符。"}
        return clean.takeUnless{it==defaultName(room)}
    }
    fun key(room:String)="rest-furniture:"+room.also{require(it in rooms)}
    fun validate(catalog:RestHomeContract.Catalog,v:Layout):Layout{
        require(v.id in rooms&&v.revision in 1 until Int.MAX_VALUE)
        val rows=v.instances.map{i->
            val a=requireNotNull(catalog.furniture[i.assetId])
            require(i.id.matches(Regex("[A-Za-z0-9_.:-]{1,160}"))&&i.assetVersion==catalog.version&&i.x.isFinite()&&i.y.isFinite()&&kotlin.math.abs(i.x)<=10000&&kotlin.math.abs(i.y)<=10000&&i.scale in .1..5.0)
            require(i.colors.all{(k,c)->k in a.colorSlots&&c.matches(Regex("#[0-9a-fA-F]{6}"))}&&(i.association==null||i.association in associations))
            require(i.targetId==null||i.association in setOf("library","vault")&&i.targetId.matches(Regex("[A-Za-z0-9_.:-]{1,160}"))){"家具回源标识无效"}
            i.copy(colors=i.colors.toSortedMap().mapValues{it.value.lowercase()})
        }
        RestHomeContract.scene(catalog,v.id,rows)
        val next=v.copy(instances=rows,name=normalizeName(v.id,v.name));require(json.encodeToString(Layout.serializer(),next).encodeToByteArray().size<=BYTES){"单房间超过 1,700,000 UTF-8 字节"}
        return next
    }
    fun encode(c:RestHomeContract.Catalog,v:Layout)=json.encodeToString(Layout.serializer(),validate(c,v))
    fun decode(c:RestHomeContract.Catalog,s:String)=validate(c,json.decodeFromString(Layout.serializer(),s))
    fun color(source:String,asset:RestHomeContract.Furniture,colors:Map<String,String>):String{
        fun rgb(s:String)=s.removePrefix("#").chunked(2).map{it.toInt(16)}
        val replacements=mutableMapOf<String,String>()
        for((k,v) in colors){
            val slot=asset.colorSlots.getValue(k);val from=rgb(slot.getValue("base"));val to=rgb(v)
            for(c in slot.values)if(c.matches(Regex("#[0-9a-fA-F]{6}")))replacements[c.lowercase()]="#"+rgb(c).mapIndexed{i,x->(x+to[i]-from[i]).coerceIn(0,255).toString(16).padStart(2,'0')}.joinToString("")
        }
        return Regex("#[0-9a-fA-F]{6}\\b").replace(source){replacements[it.value.lowercase()]?:it.value}
    }
}
