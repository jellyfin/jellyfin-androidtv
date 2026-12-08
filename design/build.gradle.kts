plugins {
	alias(libs.plugins.android.library)
}

android {
	namespace = "org.jellyfin.design"

	compileSdk {
		fromVersionCatalog(libs.versions.android.compileSdk)
	}

	defaultConfig {
		minSdk = libs.versions.android.minSdk.get().toInt()
	}

	lint {
		lintConfig = file("$rootDir/android-lint.xml")
		abortOnError = false
	}
}

dependencies {
	implementation(libs.androidx.compose.ui.graphics)
}
