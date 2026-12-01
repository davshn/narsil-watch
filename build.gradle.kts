buildscript {
    dependencies {
        constraints {
            classpath(libs.guava)
            classpath(libs.commons.lang3)
            classpath(libs.jose4j)
            classpath(libs.bouncycastle.bcprov)
            classpath(libs.bouncycastle.bcpkix)
            classpath(libs.jdom2)
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
