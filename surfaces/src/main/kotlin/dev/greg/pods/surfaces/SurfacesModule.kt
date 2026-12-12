package dev.greg.pods.surfaces

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.greg.pods.service.PodsSurface

@Module
@InstallIn(SingletonComponent::class)
abstract class SurfacesModule {
    @Binds
    @IntoSet
    abstract fun caseOpenPopup(popup: CaseOpenPopup): PodsSurface
}
