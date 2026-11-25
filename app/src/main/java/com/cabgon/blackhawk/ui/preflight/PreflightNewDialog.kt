package com.cabgon.blackhawk.ui.preflight

import android.app.Dialog
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Calendar

class PreflightNewDialog : DialogFragment() {

    @LayoutRes
    private val layoutId = R.layout.dialog_preflight_new
    private var fechaMillis = 0L
    private var hora24 = ""

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val v = layoutInflater.inflate(layoutId, null, false)
        val matOpts = listOf("1091", "1092", "1093", "1094", "1097", "1098")
        val gradoOpts = listOf(
            "Cabo",
            "Sgto. 2/o.",
            "Sgto. 1/o.",
            "Sbtte.",
            "Tte",
            "Cap. 2/o.",
            "Cap. 1/o."
        )
        val espOpts = listOf("F.A.E.E.A.", "F.A.E.M.A.")

        fun setAdapter(actv: AutoCompleteTextView, data: List<String>) {
            actv.setAdapter(
                ArrayAdapter(
                    requireContext(),
                    android.R.layout.simple_list_item_1,
                    data
                )
            )
        }

        val tilMatA = v.findViewById<TextInputLayout>(R.id.tilMatAeronave)
        val tilGrado = v.findViewById<TextInputLayout>(R.id.tilGrado)
        val tilEsp = v.findViewById<TextInputLayout>(R.id.tilEsp)
        val tilTecNom = v.findViewById<TextInputLayout>(R.id.tilTecnicoNombre)

        val etMatA = v.findViewById<AutoCompleteTextView>(R.id.etMatAeronave)
        val etGrado = v.findViewById<AutoCompleteTextView>(R.id.etGrado)
        val etEsp = v.findViewById<AutoCompleteTextView>(R.id.etEsp)
        val etTecNom = v.findViewById<TextInputEditText>(R.id.etTecnicoNombre)
        val etHsTot = v.findViewById<TextInputEditText>(R.id.etHsTot)
        val etHsDisp = v.findViewById<TextInputEditText>(R.id.etHsDisp)
        val etMatTec = v.findViewById<TextInputEditText>(R.id.etMatTec)

        setAdapter(etMatA, matOpts)
        setAdapter(etGrado, gradoOpts)
        setAdapter(etEsp, espOpts)

        val session = UserSessionStore(requireContext())
        val profile = session.getProfile()

        if (profile != null) {
            val gradoFromProfile = profile.grado
            if (gradoFromProfile.isNotBlank()) {
                etGrado.setText(gradoFromProfile, false)
            } else {
                etGrado.setText(gradoOpts.first(), false)
            }

            val espFromProfile = profile.especialidad
            if (espFromProfile.isNotBlank()) {
                etEsp.setText(espFromProfile, false)
            } else {
                etEsp.setText(espOpts.first(), false)
            }

            if (profile.nombre.isNotBlank()) etTecNom.setText(profile.nombre)
            if (profile.matricula.isNotBlank()) etMatTec.setText(profile.matricula)

            etGrado.isEnabled = false
            etEsp.isEnabled = false
            etTecNom.isEnabled = false
            etMatTec.isEnabled = false
        } else {
            etGrado.setText(gradoOpts.first(), false)
            etEsp.setText(espOpts.first(), false)
        }

        fechaMillis = arguments?.getLong(ARG_FECHA_MILLIS)?.takeIf { it > 0L }
            ?: savedInstanceState?.getLong(ARG_FECHA_MILLIS)?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        hora24 = arguments?.getString(ARG_HORA_24)
            ?: savedInstanceState?.getString(ARG_HORA_24)
            ?: formatHour(fechaMillis)
        v.findViewById<TextView>(R.id.tvFechaHoraResumen)?.text =
            getString(R.string.ui_preflight_registered_at, formatDate(fechaMillis), hora24)

        val dialog = AlertDialog.Builder(requireContext())
            .setView(v)
            .setCancelable(true)
            .setPositiveButton("Crear", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                var ok = true
                val matAeronave = etMatA.text?.toString()?.trim().orEmpty()
                val grado = etGrado.text?.toString()?.trim().orEmpty()
                val esp = etEsp.text?.toString()?.trim().orEmpty()
                val nombre = etTecNom.text?.toString()?.trim().orEmpty()

                if (matAeronave.isEmpty()) {
                    tilMatA.error = "Requerido"
                    ok = false
                } else {
                    tilMatA.error = null
                }

                if (grado.isEmpty()) {
                    tilGrado.error = "Requerido"
                    ok = false
                } else {
                    tilGrado.error = null
                }

                if (esp.isEmpty()) {
                    tilEsp.error = "Requerido"
                    ok = false
                } else {
                    tilEsp.error = null
                }

                if (nombre.isEmpty()) {
                    tilTecNom.error = "Requerido"
                    ok = false
                } else {
                    tilTecNom.error = null
                }

                if (!ok) {
                    Toast.makeText(
                        requireContext(),
                        "Completa los campos requeridos",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }

                parentFragmentManager.setFragmentResult(
                    REQUEST_KEY,
                    Bundle().apply {
                        putLong(RESULT_FECHA_MILLIS, fechaMillis)
                        putString(RESULT_HORA_24, hora24)
                        putString(RESULT_MAT_AERONAVE, matAeronave)
                        putString(RESULT_GRADO, grado)
                        putString(RESULT_ESP, esp)
                        putString(RESULT_NOMBRE, nombre)
                        putString(RESULT_HS_TOT, etHsTot.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() })
                        putString(RESULT_HS_DISP, etHsDisp.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() })
                        putString(RESULT_MAT_TEC, etMatTec.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() })
                    }
                )
                dialog.dismiss()
            }
        }

        return dialog
    }

    private fun formatDate(millis: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return "%02d/%02d/%04d".format(
            c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.MONTH) + 1,
            c.get(Calendar.YEAR)
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(ARG_FECHA_MILLIS, fechaMillis)
        outState.putString(ARG_HORA_24, hora24)
    }

    companion object {
        private const val ARG_FECHA_MILLIS = "fecha_millis"
        private const val ARG_HORA_24 = "hora24"
        const val REQUEST_KEY = "new_preflight_result"
        const val RESULT_FECHA_MILLIS = "fecha_millis"
        const val RESULT_HORA_24 = "hora24"
        const val RESULT_MAT_AERONAVE = "mat_aeronave"
        const val RESULT_GRADO = "grado"
        const val RESULT_ESP = "esp"
        const val RESULT_NOMBRE = "nombre"
        const val RESULT_HS_TOT = "hs_tot"
        const val RESULT_HS_DISP = "hs_disp"
        const val RESULT_MAT_TEC = "mat_tec"

        fun newInstance() = PreflightNewDialog().apply {
            val now = System.currentTimeMillis()
            arguments = Bundle().apply {
                putLong(ARG_FECHA_MILLIS, now)
                putString(ARG_HORA_24, formatHour(now))
            }
        }

        private fun formatHour(millis: Long): String {
            val time = Calendar.getInstance().apply { timeInMillis = millis }
            return "%02d:%02d".format(time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE))
        }
    }
}
