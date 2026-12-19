package com.delta.aeria_nexus_prototype.ui.textos

import android.content.Context
import androidx.annotation.StringRes

/**
 * Textos de pantalla fuera de Compose (ViewModels, notificaciones): salen de strings.xml
 * en el idioma del aparato, igual que stringResource. En Compose se usa stringResource.
 */
object Textos {
    private lateinit var app: Context

    fun iniciar(context: Context) {
        app = context.applicationContext
    }

    fun de(@StringRes id: Int, vararg args: Any): String = app.getString(id, *args)
}

/** Atajo de [Textos.de]: `tx(R.string.saved, nombre)`. */
fun tx(@StringRes id: Int, vararg args: Any): String = Textos.de(id, *args)
