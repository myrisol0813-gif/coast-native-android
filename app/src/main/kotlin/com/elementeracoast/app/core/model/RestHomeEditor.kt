package com.elementeracoast.app.core.model

import kotlinx.serialization.json.*
import com.elementeracoast.app.core.network.CoastApiClient

/** A draft is not a model action. An online revision is distinct from the
 * transient editing revision. Commit returns only server-confirmed content. */
internal class RestHomeEditor(
    private val catalog:RestHomeContract.Catalog, private val initial:RestHomeContract.Household,
    val baseRevision:Int
){
    private val undo=ArrayDeque<RestHomeContract.Household>()
    var document=RestHomeContract.validate(catalog,initial);private set
    var pose="idle";private set
    val canUndo get()=undo.isNotEmpty()
    init{require(baseRevision>=0&&(baseRevision==0||document.revision==baseRevision))}
    fun edit(edit:RestHomeContract.Edit){
        val next=RestHomeContract.apply(catalog,document,document.revision,edit)
        undo.addLast(document);if(undo.size>64)undo.removeFirst();document=next
    }
    fun previewPose(value:String){require(value in setOf("idle","cling","cheer","sad","sit","sleep"));pose=value}
    fun undo(){if(undo.isNotEmpty())document=RestHomeContract.validate(catalog,undo.removeLast().copy(revision=document.revision+1))}
    fun discard()=RestHomeContract.validate(catalog,initial)
    fun payload()=Json.parseToJsonElement(RestHomeContract.encode(catalog,document)).jsonObject
    fun verifiedSaved(response:JsonObject):RestHomeContract.Household{
        val saved=requireNotNull(RestHomeContract.decodeReceipt(catalog,response))
        require(saved.revision==baseRevision+1)
        require(saved==document.copy(revision=saved.revision)){"形象库保存结果未确认。"}
        return saved
    }
    suspend fun commit(api:CoastApiClient)=verifiedSaved(api.putRestHomeAppearance(baseRevision,payload()))
    companion object{
        fun fromResponse(catalog:RestHomeContract.Catalog,response:JsonObject,default:()->RestHomeContract.Household):RestHomeEditor{
            val saved=RestHomeContract.decodeReceipt(catalog,response)
            return RestHomeEditor(catalog,saved?:default(),saved?.revision?:0)
        }
    }
}
