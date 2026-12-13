package it.skrape.skrapeitexample

import android.content.res.Resources
import it.skrape.core.htmlDocument

data class SampleProfile(val name: String, val role: String)

internal fun loadSampleProfiles(resources: Resources): List<SampleProfile> {
    val html = resources.openRawResource(R.raw.sample_profiles).bufferedReader().use { it.readText() }
    return htmlDocument(html) {
        findAll("#profiles > li") {
            map { profile ->
                SampleProfile(
                    name = profile.findFirst(".profile-name").text,
                    role = profile.findFirst(".profile-role").text,
                )
            }
        }
    }
}
