package com.openzeekr.app.net.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
enum class GrilleFinish { BODY_COLOUR, CHROME }

private val grilleFields = setOf(
    "frontgrille", "frontgrillecolour", "frontgrillecolor", "frontgrillefinish",
    "grillecolour", "grillecolor", "grillefinish", "前格栅", "前格栅颜色",
)
// The official vehicle-config response represents fitted options in mainFeature,
// with a family label/code and a feature name or engineering description.
private val grilleLabelFields = setOf("featurefamilyname", "featurefamilycode", "featurename", "optionname", "name", "label")
private val grilleValueFields = setOf(
    "featurename", "engineeringdesc", "featurevalue", "optionvalue", "value", "valuename", "finish", "colour", "color",
)
private val availableOptionFields = setOf("availableoptions", "availablegrilles", "grilleoptions", "configoptions")

private fun grilleToken(value: String) = value.lowercase().filter(Char::isLetterOrDigit)

private fun grilleFinish(value: JsonElement?): GrilleFinish? =
    when ((value as? JsonPrimitive)?.contentOrNull?.let(::grilleToken)) {
        "bodycolor", "bodycolour", "bodycolored", "bodycoloured", "bodycolorgrille", "bodycolourgrille",
        "bodycoloredfrontgrille", "bodycolouredfrontgrille", "同色", "车身同色", "车身色" -> GrilleFinish.BODY_COLOUR
        "chrome", "silverchrome", "highglosssilverchrome", "mirrorchrome", "mirrorstyle",
        "chromegrille", "chromefrontgrille", "镀铬", "高亮银镀铬", "镜面格栅" -> GrilleFinish.CHROME
        else -> null
    }

/** Read an explicit fitted grille description only. Paint and platform codes are shared by both finishes. */
internal fun reportedGrilleFinish(data: JsonElement?): GrilleFinish? {
    val finishes = mutableSetOf<GrilleFinish>()
    fun add(value: JsonElement?) {
        grilleFinish(value)?.let(finishes::add)
    }
    fun visit(node: JsonElement?) {
        when (node) {
            is JsonObject -> {
                if ((node["selected"] as? JsonPrimitive)?.contentOrNull == "false") return
                val isGrilleOption = node.any { (key, value) ->
                    grilleToken(key) in grilleLabelFields && value is JsonPrimitive &&
                        value.contentOrNull?.let(::grilleToken) in grilleFields
                }
                node.forEach { (key, value) ->
                    val field = grilleToken(key)
                    if (field in availableOptionFields) return@forEach
                    if (field in grilleFields) {
                        add(value)
                        (value as? JsonObject)?.forEach { (optionKey, optionValue) ->
                            if (grilleToken(optionKey) in grilleValueFields + grilleLabelFields) add(optionValue)
                        }
                    } else if (isGrilleOption && field in grilleValueFields) {
                        add(value)
                    }
                    visit(value)
                }
            }
            is JsonArray -> node.forEach(::visit)
            else -> Unit
        }
    }
    visit(data)
    return finishes.singleOrNull()
}
