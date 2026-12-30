package ai.antigem.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import ai.antigem.R

/**
 * Renders the Spark app logo.
 */
@Composable
fun AppIconImage(contentDescription: String?, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.spark_logo),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}
