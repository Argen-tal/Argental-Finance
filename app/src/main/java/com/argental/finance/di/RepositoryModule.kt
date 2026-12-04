package com.argental.finance.di

import com.argental.finance.core.time.SystemTimeProvider
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.RoomTransactionRunner
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.SharedPrefsCategorySeedTracker
import com.argental.finance.data.repository.SharedPrefsPrimaryCurrencyStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindTransactionRunner(
        impl: RoomTransactionRunner
    ): TransactionRunner

    @Binds
    @Singleton
    abstract fun bindTimeProvider(
        impl: SystemTimeProvider
    ): TimeProvider

    @Binds
    @Singleton
    abstract fun bindPrimaryCurrencyStore(
        impl: SharedPrefsPrimaryCurrencyStore
    ): PrimaryCurrencyStore

    @Binds
    @Singleton
    abstract fun bindCategorySeedTracker(
        impl: SharedPrefsCategorySeedTracker
    ): CategorySeedTracker
}
