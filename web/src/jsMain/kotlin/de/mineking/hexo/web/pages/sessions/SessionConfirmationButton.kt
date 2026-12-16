package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.role
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.solidButtonClasses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun SessionConfirmationButton(
    key: Any?,
    confirmed: Boolean,
    enabled: Boolean = true,
    label: String,
    pendingLabel: String,
    confirmedLabel: String,
    errorLabel: String,
    icon: @Composable () -> Unit = {},
    confirm: suspend () -> Result<Unit, Nothing>,
) {
    val scope = rememberCoroutineScope()
    var pending by remember(key) { mutableStateOf(false) }
    var error by remember(key, confirmed) { mutableStateOf(false) }
    val canConfirm = enabled && !pending && !confirmed

    Div({ classes("flex", "flex-col", "items-center", "gap-2") }) {
        Button({
            classes("w-full", "rounded-xl", "border", "px-4", "py-3", "text-sm", "font-bold", "transition-colors")
            classes("inline-flex", "items-center", "justify-center", "gap-2")
            solidButtonClasses(Color.Sky, canConfirm)
            attr("aria-busy", pending.toString())
            if (!canConfirm) disabled()
            onClick {
                if (!canConfirm) return@onClick
                pending = true
                error = false
                scope.launch {
                    try {
                        error = withTimeout(15.seconds) { confirm() } is Result.Error
                    } catch (_: TimeoutCancellationException) {
                        error = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        pending = false
                    }
                }
            }
        }) {
            icon()
            Text(
                when {
                    confirmed -> confirmedLabel
                    pending -> pendingLabel
                    else -> label
                },
            )
        }
        if (error && !confirmed) {
            Span({
                classes("text-xs", "text-rose-300")
                role("alert")
            }) { Text(errorLabel) }
        }
    }
}
