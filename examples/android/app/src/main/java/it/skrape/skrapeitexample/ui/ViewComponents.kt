package it.skrape.skrapeitexample.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import it.skrape.skrapeitexample.R
import it.skrape.skrapeitexample.SampleProfile

@Composable
internal fun SkrapeItLogo() {
    Image(
        modifier = Modifier.size(150.dp),
        painter = painterResource(id = R.drawable.logo),
        contentDescription = "logo",
    )
}


@Composable
private fun Tile(content: @Composable () -> Unit) {
    Surface(
        color = Color(0xFFfeefbc),
        shape = RoundedCornerShape(8.dp),
        elevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        content = content
    )
}

@Composable
internal fun ProfileTile(profile: SampleProfile) {
    Tile {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(profile.name, style = MaterialTheme.typography.h6)
            Text(profile.role, style = MaterialTheme.typography.body2)
        }
    }
}

@Composable
internal fun HintText() {
    Tile {
        Text(
            text = "Parse the bundled HTML page to extract and display sample contributor profiles.",
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
    }
}
