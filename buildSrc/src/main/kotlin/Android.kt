import com.android.build.api.dsl.CompileSdkSpec
import org.gradle.api.provider.Provider

fun CompileSdkSpec.fromVersionCatalog(compileSdk: Provider<String>) {
	val levels = compileSdk.get().split('.', limit = 2)
	val major = levels.first().toInt()
	val minor = levels.getOrNull(1)?.toInt()

	version = release(major) {
		minorApiLevel = minor?.takeIf { it != 0 }
	}
}
