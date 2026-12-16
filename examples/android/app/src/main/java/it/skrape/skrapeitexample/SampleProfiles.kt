package it.skrape.skrapeitexample

import android.content.res.Resources
import it.skrape.core.extractor
import it.skrape.core.htmlDocument

data class SampleProfile(val name: String, val role: String)

private val profile = extractor {
    SampleProfile(
        name = ".profile-name" { text },
        role = ".profile-role" { text },
    )
}

internal fun loadSampleProfiles(resources: Resources): List<SampleProfile> {
    val html = resources.openRawResource(R.raw.sample_profiles).bufferedReader().use { it.readText() }
    return htmlDocument(html) {
        "#profiles > li" { each(profile) }
    }
}
