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
