// exact-glass on Android: the package's one extension, which serves the `glass-view` view (GlassView.kt).
package uz.softwhere.exactglass

import android.content.Context
import android.view.View
import dev.exact.canvas.ExactExtension
import dev.exact.canvas.ExtensionContext
import org.json.JSONObject

class GlassModule(context: ExtensionContext) : ExactExtension(context) {
    override fun later(name: String, args: JSONObject, reply: (JSONObject) -> Unit) = reply(JSONObject().put("error", "NotSupportedError"))

    override fun view(tag: String, session: String, id: String, context: Context, props: JSONObject, emit: (String, String) -> Unit): View {
        require(tag == "glass-view") { "no view $tag" }
        return GlassView(context, this.context::log).also { it.set(GlassProps.from(props::opt)) }
    }

    override fun update(view: View, props: JSONObject) { (view as? GlassView)?.set(GlassProps.from(props::opt)) }

    override fun destroyView(view: View) { (view as? GlassView)?.release() }
}
