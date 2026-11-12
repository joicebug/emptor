package com.emptor.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 首日占位：只显示一行文案，确认工程能装能起。
 * 接上 EngineApi 后换成 HomeScreen(summary, onOpenPoint)（TODO A）。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface {
                    Text(text = "emptor · 交易有据", modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
}