package io.github.kalesomd.hdrezka

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Простой экран настроек, управляемый пультом (FR-9). Пока это диалог:
 * до этапа 6 отдельного экрана нет, вход — MENU/INFO в MainActivity.
 */
object SettingsDialog {

    fun show(
        activity: Activity,
        settings: SettingsStore,
        onChange: () -> Unit,
        onCreated: (AlertDialog) -> Unit = {},
    ): AlertDialog {
        lateinit var dialog: AlertDialog

        fun reopen() {
            activity.window.decorView.post { show(activity, settings, onChange, onCreated) }
        }

        val labels = arrayOf(
            activity.getString(R.string.settings_seek_step, settings.seekStepSeconds),
            activity.getString(R.string.settings_resume_rewind, settings.resumeRewindSeconds),
            activity.getString(R.string.settings_subtitle_scale, settings.subtitleScale),
            activity.getString(
                R.string.settings_mirror_mode,
                activity.getString(
                    if (settings.mirrorMode == SettingsStore.MIRROR_AUTO_STARTUP) {
                        R.string.settings_mirror_auto
                    } else {
                        R.string.settings_mirror_ask
                    },
                ),
            ),
            activity.getString(
                R.string.settings_autoplay,
                activity.getString(if (settings.autoplayResume) R.string.settings_on else R.string.settings_off),
            ),
        )

        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_title)
            .setAdapter(tvAdapter(activity, labels)) { _, which ->
                when (which) {
                    0 -> showChoice(
                        activity = activity,
                        titleRes = R.string.settings_choice_seek,
                        labels = SettingsStore.SEEK_STEPS.map {
                            activity.getString(R.string.settings_value_seconds, it)
                        }.toTypedArray(),
                        checked = SettingsStore.SEEK_STEPS.indexOf(settings.seekStepSeconds),
                        onSelected = { index ->
                            settings.seekStepSeconds = SettingsStore.SEEK_STEPS[index]
                            onChange()
                        },
                        onDone = {
                            dialog.dismiss()
                            reopen()
                        },
                    )

                    1 -> showChoice(
                        activity = activity,
                        titleRes = R.string.settings_choice_rewind,
                        labels = SettingsStore.REWIND_STEPS.map {
                            activity.getString(R.string.settings_value_seconds, it)
                        }.toTypedArray(),
                        checked = SettingsStore.REWIND_STEPS.indexOf(settings.resumeRewindSeconds),
                        onSelected = { index ->
                            settings.resumeRewindSeconds = SettingsStore.REWIND_STEPS[index]
                            onChange()
                        },
                        onDone = {
                            dialog.dismiss()
                            reopen()
                        },
                    )

                    2 -> showChoice(
                        activity = activity,
                        titleRes = R.string.settings_choice_subtitles,
                        labels = SettingsStore.SUBTITLE_SCALES.map {
                            activity.getString(R.string.settings_value_percent, it)
                        }.toTypedArray(),
                        checked = SettingsStore.SUBTITLE_SCALES.indexOf(settings.subtitleScale),
                        onSelected = { index ->
                            settings.subtitleScale = SettingsStore.SUBTITLE_SCALES[index]
                            onChange()
                        },
                        onDone = {
                            dialog.dismiss()
                            reopen()
                        },
                    )

                    3 -> showChoice(
                        activity = activity,
                        titleRes = R.string.settings_choice_mirror,
                        labels = arrayOf(
                            activity.getString(R.string.settings_mirror_ask),
                            activity.getString(R.string.settings_mirror_auto),
                        ),
                        checked = settings.mirrorMode,
                        onSelected = { index ->
                            settings.mirrorMode = index
                            onChange()
                        },
                        onDone = {
                            dialog.dismiss()
                            reopen()
                        },
                    )

                    4 -> showChoice(
                        activity = activity,
                        titleRes = R.string.settings_choice_autoplay,
                        labels = arrayOf(
                            activity.getString(R.string.settings_on),
                            activity.getString(R.string.settings_off),
                        ),
                        checked = if (settings.autoplayResume) 0 else 1,
                        onSelected = { index ->
                            settings.autoplayResume = index == 0
                            onChange()
                        },
                        onDone = {
                            dialog.dismiss()
                            reopen()
                        },
                    )
                }
            }
            .setNegativeButton(R.string.settings_close, null)
            .create()

        dialog.show()
        onCreated(dialog)
        return dialog
    }

    private fun showChoice(
        activity: Activity,
        titleRes: Int,
        labels: Array<String>,
        checked: Int,
        onSelected: (Int) -> Unit,
        onDone: () -> Unit,
    ) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setSingleChoiceItems(tvAdapter(activity, labels), checked) { choiceDialog, which ->
                onSelected(which)
                choiceDialog.dismiss()
                onDone()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun tvAdapter(activity: Activity, labels: Array<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent)
                (view as TextView).apply {
                    textSize = 22f
                    setPadding(48, 24, 48, 24)
                }
                return view
            }
        }
}
