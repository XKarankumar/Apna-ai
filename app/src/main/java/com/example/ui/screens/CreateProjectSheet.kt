package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.ProjectFramework
import com.example.data.model.QuotaSummary
import com.example.ui.AiActionState
import com.example.ui.theme.CoralError
import com.example.ui.theme.CoralErrorContainer
import com.example.ui.theme.StudioOutline

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProjectSheet(
    quotaSummary: QuotaSummary,
    aiState: AiActionState,
    onDismiss: () -> Unit,
    onGenerateWithAi: (String, ProjectFramework?) -> Unit,
    onCreateStarter: (String, ProjectFramework) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var prompt by remember { mutableStateOf("") }
    var selectedFramework by remember { mutableStateOf<ProjectFramework?>(null) }
    var starterName by remember { mutableStateOf("") }

    val quickPrompts = listOf(
        "Interactive Pomodoro timer with task list and dark theme",
        "Personal expense tracker with monthly summary cards",
        "Responsive developer portfolio page with project showcase",
        "Unit converter utility with instant live calculations"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "New App Project",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "AI: ${quotaSummary.aiRemaining}/${quotaSummary.aiLimit} left",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Describe the application you want to build") },
                placeholder = { Text("e.g., Build a budget tracker web app with category totals and dark mode...") },
                minLines = 3,
                maxLines = 6,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_prompt_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { idea ->
                    SuggestionChip(
                        onClick = { prompt = idea },
                        label = { Text(if (idea.length > 32) idea.take(32) + "..." else idea) }
                    )
                }
            }

            Text(
                text = "Target Project Adapter",
                style = MaterialTheme.typography.labelLarge
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFramework == null,
                    onClick = { selectedFramework = null },
                    label = { Text("Auto-detect") }
                )
                listOf(
                    ProjectFramework.HTML_CSS_JS,
                    ProjectFramework.ANDROID_GRADLE,
                    ProjectFramework.FLUTTER,
                    ProjectFramework.REACT
                ).forEach { fw ->
                    FilterChip(
                        selected = selectedFramework == fw,
                        onClick = { selectedFramework = fw },
                        label = { Text(fw.shortBadge) }
                    )
                }
            }

            if (aiState is AiActionState.Error) {
                Surface(
                    color = CoralErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, CoralError.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = aiState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = CoralError,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val isLoading = aiState is AiActionState.Loading
            Button(
                onClick = { onGenerateWithAi(prompt, selectedFramework) },
                enabled = !isLoading && prompt.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("generate_project_submit")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Generating source code with Gemini...")
                } else {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generate Real Source Code")
                }
            }

            HorizontalDivider(color = StudioOutline)

            Text(
                text = "Or start from a clean template (0 AI quota)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = starterName,
                onValueChange = { starterName = it },
                label = { Text("Starter Project Name") },
                placeholder = { Text("My Starter App") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("starter_name_input")
            )

            OutlinedButton(
                onClick = {
                    val fw = selectedFramework ?: ProjectFramework.HTML_CSS_JS
                    onCreateStarter(starterName, fw)
                },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("create_starter_button")
            ) {
                Icon(Icons.Default.Code, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create ${(selectedFramework ?: ProjectFramework.HTML_CSS_JS).shortBadge} Starter")
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
