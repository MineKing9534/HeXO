package de.mineking.hexo.web.components

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.navigation.BasePath
import com.varabyte.kobweb.silk.components.icons.lucide.LucideGlobe
import de.mineking.hexo.game.model.DataProvider
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

private const val HDS_ICON_URL = "https://hexo.did.science/favicon.png"

@Composable
fun DataProviderIndicator(provider: DataProvider) {
    Div({ classes("flex", "w-12", "shrink-0", "flex-col", "items-center", "justify-center", "gap-1") }) {
        DataProviderIcon(provider, "size-6")
        Span({ classes("text-center", "text-xs", "font-mono", "font-semibold", "tracking-wider", "text-slate-400") }) {
            Text(provider.label)
        }
    }
}

@Composable
fun DataProviderIcon(provider: DataProvider, size: String = "size-5") {
    when (provider.id) {
        DataProvider.HMD.id -> Img(BasePath.prependTo("/favicon.png"), "") {
            classes(size, "rounded-sm", "object-contain")
        }

        DataProvider.HDS.id -> Img(HDS_ICON_URL, "") {
            classes(size, "rounded-full", "object-contain")
        }

        else -> LucideGlobe(Modifier.ariaHidden().attrsModifier {
            classes(size, "text-slate-400")
        })
    }
}
