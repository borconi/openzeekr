package com.openzeekr.app.net.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrilleFinishTest {
    @Test fun readsAnExplicitGrilleFinishInTheVehicleList() {
        val data = Json.parseToJsonElement(
            """{"vin":"fixture-009","appInnerCode":"EF1E-M-R","colorName":"Mineral Green","frontGrilleColour":"Body Colour"}""",
        )
        assertEquals(GrilleFinish.BODY_COLOUR, VehicleGarage.parse(data)?.grilleFinish)
    }

    @Test fun readsTheFinishFromANamedBuildOption() {
        val data = Json.parseToJsonElement(
            """{"equipment":[{"featureName":"Front Grille Colour","featureValue":"High Gloss Silver Chrome"}]}""",
        )
        assertEquals(GrilleFinish.CHROME, reportedGrilleFinish(data))
    }

    @Test fun readsAnExplicitGrilleFromTheOfficialFactoryFeatureFormat() {
        val data = Json.parseToJsonElement(
            """
            {"vehicleTypeDescription":"Zeekr 009",
             "mainFeature":[
               {"featureFamilyCode":"Ex_decoration","featureCode":"I43","featureName":"Mineral Green"},
               {"featureFamilyName":"Front Grille Colour","featureName":"High Gloss Silver Chrome"}
             ]}
            """.trimIndent(),
        )
        assertEquals(GrilleFinish.CHROME, reportedGrilleFinish(data))
    }

    @Test fun doesNotInferGrilleFinishFromAnAssemblyOrPaintCode() {
        val data = Json.parseToJsonElement(
            """
            {"appInnerCode":"EF1E-A2-MR",
             "mainFeature":[
               {"featureFamilyCode":"Ex_decoration","featureCode":"I43","featureName":"Mineral Green"},
               {"featureFamilyCode":"assembly","featureCode":"example","featureName":"Chrome"}
             ]}
            """.trimIndent(),
        )
        assertNull(reportedGrilleFinish(data))
    }

    @Test fun ignoresPaintModelCodesUnrelatedChromeAndOptionalEquipment() {
        val data = Json.parseToJsonElement(
            """
            {"appInnerCode":"EF1E-M-R","colorName":"Mineral Green","trim":"chrome",
             "availableOptions":[{"frontGrille":"Chrome"}]}
            """.trimIndent(),
        )
        assertNull(reportedGrilleFinish(data))
    }

    @Test fun doesNotChooseBetweenConflictingFittedDescriptions() {
        val data = Json.parseToJsonElement(
            """{"frontGrille":"Body Colour","grilleColor":"Chrome"}""",
        )
        assertNull(reportedGrilleFinish(data))
    }
}
