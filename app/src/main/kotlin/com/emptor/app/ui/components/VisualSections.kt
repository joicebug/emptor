package com.emptor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Decorative geometry supports the page's actual purpose, never a fake data chart. */
@Composable
internal fun VisualBanner(title:String, body:String, motif:EvidenceMotif, modifier:Modifier=Modifier) {
    Row(modifier.fillMaxWidth().background(EditPalette.Cream,RoundedCornerShape(22.dp))
        .border(1.dp,EditPalette.Outline,RoundedCornerShape(22.dp)).padding(16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(title,fontSize=18.sp,fontWeight=FontWeight.SemiBold,color=EditPalette.Ink)
            CalmMeta(body)
        }
        EvidenceArt(motif,Modifier.size(80.dp))
    }
}

@Composable
internal fun MetricStrip(metrics:List<Pair<String,String>>) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        metrics.forEach { (label,value) ->
            Column(Modifier.weight(1f).background(EditPalette.Cream,RoundedCornerShape(14.dp)).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(value,fontSize=22.sp,fontWeight=FontWeight.SemiBold,color=EditPalette.Ink)
                CalmMeta(label)
            }
        }
    }
}
