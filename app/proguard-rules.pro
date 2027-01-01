# Regras do R8 para o build de release.

# Navigation Compose com rotas tipadas: um argumento de rota do tipo enum é achado pelo nome da classe
# (Class.forName). Se o R8 renomear o enum, o app fecha ao abrir a tela (20/12/2026, InventorySource). Mantém só os
# NOMES dos enums do app (o R8 ainda pode remover os que não são usados).
-keepnames enum com.gtranca.** { *; }

# Continuar com Google (§18.1): o provedor do Play Services é achado pelo nome da classe.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
