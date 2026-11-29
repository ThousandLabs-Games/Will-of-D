package com.thousandlabs.willofd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.core.view.inputmethod.EditorInfoCompat

/**
 * Clavier « incognito » : tant que [actif] est vrai (onglet privé), chaque champ de saisie demande au clavier
 * de ne rien apprendre ni retenir de ce qui est tapé (mots, adresses, suggestions personnalisées).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ClavierPrive(actif: Boolean, contenu: @Composable () -> Unit) {
    val prive by rememberUpdatedState(actif)
    InterceptPlatformTextInput(
        interceptor = { requete, suivant ->
            if (!prive) {
                suivant.startInputMethod(requete)
            } else {
                val modifiee = PlatformTextInputMethodRequest { attributs ->
                    requete.createInputConnection(attributs).also {
                        attributs.imeOptions = attributs.imeOptions or EditorInfoCompat.IME_FLAG_NO_PERSONALIZED_LEARNING
                    }
                }
                suivant.startInputMethod(modifiee)
            }
        },
        content = contenu
    )
}
