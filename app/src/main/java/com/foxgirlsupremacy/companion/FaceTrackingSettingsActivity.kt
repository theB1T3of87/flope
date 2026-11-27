package com.foxgirlsupremacy.companion

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/** Live inspector for the MediaPipe values forwarded to the Cubism renderer. */
class FaceTrackingSettingsActivity : AppCompatActivity() {
    private lateinit var settings: Settings
    private lateinit var status: TextView
    private lateinit var renderFps: TextView
    private lateinit var fps: TextView
    private val values = linkedMapOf<String, TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private val diagnostics by lazy { getSharedPreferences(FaceTrackingDiagnostics.PREFS, MODE_PRIVATE) }

    private val refresh = object : Runnable {
        override fun run() {
            renderDiagnostics()
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = Settings(this)
        setTheme(themeForMenuColor(settings.menuColor))
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(TextView(this).apply {
            text = "Face tracking"
            textSize = 26f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Valores em tempo real enviados ao Live2D Cubism."
            textSize = 14f
            alpha = 0.75f
            setPadding(0, dp(6), 0, dp(16))
        })

        status = addLine(root, "Estado: aguardando câmera")
        renderFps = addLine(root, "FPS de renderização (meta: 60): 0")
        fps = addLine(root, "FPS do rastreamento facial: 0")
        section(root, "Cabeça")
        parameter(root, "ParamAngleX", FaceTrackingDiagnostics.ANGLE_X, "Rotação esquerda / direita")
        parameter(root, "ParamAngleY", FaceTrackingDiagnostics.ANGLE_Y, "Rotação cima / baixo")
        parameter(root, "ParamAngleZ", FaceTrackingDiagnostics.ANGLE_Z, "Inclinação")
        parameter(root, "ParamBodyAngleX", FaceTrackingDiagnostics.BODY_ANGLE_X, "Movimento secundário do corpo")
        section(root, "Olhos")
        parameter(root, "ParamEyeLOpen", FaceTrackingDiagnostics.EYE_L, "Abertura do olho esquerdo")
        parameter(root, "ParamEyeROpen", FaceTrackingDiagnostics.EYE_R, "Abertura do olho direito")
        parameter(root, "ParamEyeBallX", FaceTrackingDiagnostics.GAZE_X, "Direção horizontal do olhar")
        parameter(root, "ParamEyeBallY", FaceTrackingDiagnostics.GAZE_Y, "Direção vertical do olhar")
        section(root, "Boca e expressão")
        parameter(root, "ParamMouthOpenY", FaceTrackingDiagnostics.MOUTH_OPEN, "Abertura da boca")
        parameter(root, "ParamMouthForm", FaceTrackingDiagnostics.MOUTH_FORM, "Sorriso / tristeza")
        section(root, "Ajustes")
        slider(root, "Sensibilidade", 0.5f, 2f, 0.05f, settings.trackingSensitivity) {
            settings.trackingSensitivity = it
        }
        slider(root, "Suavização", 0.1f, 0.9f, 0.05f, settings.trackingSmoothing) {
            settings.trackingSmoothing = it
        }
        root.addView(MaterialButton(this).apply {
            text = "Calibrar posição neutra"
            setOnClickListener {
                settings.calibrationRevision = settings.calibrationRevision + 1
                text = "Calibração solicitada"
                postDelayed({ text = "Calibrar posição neutra" }, 1400L)
            }
        })
        root.addView(TextView(this).apply {
            text = "Olhe para a câmera em posição natural antes de calibrar. A referência neutra será redefinida sem reiniciar o aplicativo."
            textSize = 12f
            alpha = 0.7f
            setPadding(0, dp(8), 0, dp(12))
        })
        root.addView(MaterialButton(this).apply {
            text = "Voltar"
            setOnClickListener { finish() }
        })
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun renderDiagnostics() {
        val enabled = diagnostics.getBoolean(FaceTrackingDiagnostics.ENABLED, false)
        val detected = diagnostics.getBoolean(FaceTrackingDiagnostics.FACE_DETECTED, false)
        status.text = when {
            !enabled -> "Estado: rastreamento desligado"
            detected -> "Estado: rosto detectado"
            else -> "Estado: câmera ativa, procurando rosto"
        }
        renderFps.text = "FPS de renderização (meta: 60): " +
            diagnostics.getFloat(FaceTrackingDiagnostics.RENDER_FPS, 0f).roundToInt()
        fps.text = "FPS do rastreamento facial: " +
            diagnostics.getFloat(FaceTrackingDiagnostics.FPS, 0f).roundToInt()
        values.forEach { (key, view) ->
            view.text = String.format(java.util.Locale.US, "%.3f", diagnostics.getFloat(key, 0f))
        }
    }

    private fun parameter(parent: LinearLayout, name: String, key: String, description: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = name
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val value = TextView(this).apply {
            text = "0.000"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        top.addView(value)
        row.addView(top)
        row.addView(TextView(this).apply {
            text = description
            textSize = 12f
            alpha = 0.7f
        })
        parent.addView(row)
        values[key] = value
    }

    private fun slider(parent: LinearLayout, label: String, min: Float, max: Float, step: Float, initial: Float, changed: (Float) -> Unit) {
        val valueText = addLine(parent, label + ": " + String.format(java.util.Locale.US, "%.2f", initial))
        parent.addView(Slider(this).apply {
            valueFrom = min
            valueTo = max
            stepSize = 0f // Continuous values: the persisted default 0.42 is not aligned to 0.05 steps.
            value = initial.coerceIn(min, max)
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    changed(value)
                    valueText.text = label + ": " + String.format(java.util.Locale.US, "%.2f", value)
                }
            }
        })
    }

    private fun section(parent: LinearLayout, label: String) {
        parent.addView(TextView(this).apply {
            text = label
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(8))
        })
    }

    private fun addLine(parent: LinearLayout, value: String): TextView =
        TextView(this).apply {
            text = value
            textSize = 14f
            setPadding(0, dp(4), 0, dp(4))
            parent.addView(this)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun themeForMenuColor(color: String): Int = when (color.uppercase()) {
        "#F44336" -> R.style.Theme_VTuber_Red
        "#FDD835" -> R.style.Theme_VTuber_Yellow
        "#4CAF50" -> R.style.Theme_VTuber_Green
        "#2196F3" -> R.style.Theme_VTuber_Blue
        "#00BCD4" -> R.style.Theme_VTuber_Cyan
        "#E91E63" -> R.style.Theme_VTuber_Pink
        "#9C27B0" -> R.style.Theme_VTuber_Purple
        else -> R.style.Theme_VTuber
    }
}
