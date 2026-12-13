package app.cue.launcher.watch.widget

import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService

@AssociateWithGlanceWearWidget(CueWidget::class)
class CueWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = CueWidget()
}
