package com.coinchecker.android.ui.add

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.coinchecker.android.R
import kotlin.math.abs

@Composable
internal fun CameraZoomSelector(
    ratios: List<Float>,
    selectedRatio: Float,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ratios.isEmpty()) return
    Row(
        modifier = modifier
            .background(
                color = Color.Black.copy(alpha = 0.5f),
                shape = RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ratios.forEach { ratio ->
            FilterChip(
                selected = abs(selectedRatio - ratio) < 0.05f,
                onClick = { onSelect(ratio) },
                label = {
                    Text(
                        text = stringResource(
                            R.string.zoom_preset,
                            formatCameraZoomRatio(ratio),
                        ),
                    )
                },
                modifier = Modifier.padding(2.dp),
            )
        }
    }
}
