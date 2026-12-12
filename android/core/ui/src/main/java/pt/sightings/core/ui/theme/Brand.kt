package pt.sightings.core.ui.theme

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import pt.sightings.core.ui.R

/** The green of the app icon's background, used for the name and the navigation icons. */
val SightingsGreen = Color(0xFF2E6B3F)

/**
 * The app's name as a small logo: bold, in the icon's green, with the icon's leaf as the dot of
 * the first i (a dotless "ı" with the leaf drawn above it). Sizes are in sp, so the leaf grows
 * with the text when the phone's font size is larger. Screen readers just hear "Sightings".
 */
@Composable
fun SightingsWordmark(modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = SightingsGreen)
    val name = stringResource(R.string.app_wordmark)
    val leaf = painterResource(R.drawable.ic_leaf)
    val density = LocalDensity.current
    val leafWidth = with(density) { 7.sp.toPx() }
    val leafHeight = with(density) { 8.5.sp.toPx() }
    val leafTop = with(density) { 1.sp.toPx() }
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = name },
    ) {
        Text("S", style = style, modifier = Modifier.clearAndSetSemantics {})
        Text(
            "ı", // dotless i: the leaf is its dot
            style = style,
            modifier = Modifier
                .clearAndSetSemantics {}
                .drawWithContent {
                    drawContent()
                    // Drawn over the letter without taking any space, so the spacing stays a word's.
                    translate(left = (size.width - leafWidth) / 2 + leafWidth * 0.15f, top = leafTop) {
                        with(leaf) { draw(Size(leafWidth, leafHeight), colorFilter = ColorFilter.tint(SightingsGreen)) }
                    }
                },
        )
        Text("ghtings", style = style, modifier = Modifier.clearAndSetSemantics {})
    }
}

@Preview(showBackground = true)
@Composable
private fun WordmarkPreview() {
    SightingsTheme { SightingsWordmark() }
}
