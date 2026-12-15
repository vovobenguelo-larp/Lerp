package com.bolinha.bot

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        col.addView(TextView(this).apply {
            text = "Ball Sort Bot"
            textSize = 26f
        })
        col.addView(TextView(this).apply {
            textSize = 16f
            setPadding(0, 32, 0, 32)
            text = "1) Toque em \"Ativar acessibilidade\" e ligue o serviço \"Ball Sort Bot\".\n\n" +
                "Se o Android bloquear (configurações restritas), toque em \"Informações do app\", " +
                "abra o menu ⋮ no canto e escolha \"Permitir configurações restritas\". Depois volte e ligue o serviço.\n\n" +
                "2) Abra o jogo Ball Sort. Vai aparecer um botão verde \"▶ JOGAR\" flutuando na tela.\n\n" +
                "3) Toque nele. O bot joga sozinho, passa de nível e aperta Próximo/Jogar. Toque de novo para parar. " +
                "Você pode arrastar o botão para outro lugar."
        })
        col.addView(Button(this).apply {
            text = "Ativar acessibilidade"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        col.addView(Button(this).apply {
            text = "Informações do app (configurações restritas)"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        })
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
