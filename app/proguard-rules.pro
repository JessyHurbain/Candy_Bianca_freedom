# Règles R8 pour Candy Bianca.
# Les activités, le service, les récepteurs, le fournisseur et le widget sont
# déclarés dans le manifeste : Android Gradle les conserve automatiquement.

# ZXing : ignorer les classes optionnelles absentes de la bibliothèque core.
-dontwarn com.google.zxing.**
