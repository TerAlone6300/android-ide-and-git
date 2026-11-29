package com.ide.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

class MainActivity : ComponentActivity() {
    private var activeProject by mutableStateOf<File?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val project = activeProject
            if (project == null) {
                ProjectManager(onOpenProject = { activeProject = it })
            } else {
                AndroidIdeApp(workspace = project, onExitProject = { activeProject = null })
            }
        }
    }
}
