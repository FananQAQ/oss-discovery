package com.lion.ossdiscovery.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path

interface GithubApi {
    @GET("repos/{owner}/{repo}")
    suspend fun getRepository(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
    ): GithubRepoDto
}

@Serializable
data class GithubRepoDto(
    @SerialName("full_name") val fullName: String,
    val name: String,
    val owner: GithubOwnerDto? = null,
    val description: String? = null,
    @SerialName("stargazers_count") val stars: Int = 0,
    val language: String? = null,
    val topics: List<String> = emptyList(),
    val license: GithubLicenseDto? = null,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val archived: Boolean = false,
)

@Serializable
data class GithubOwnerDto(
    val login: String = "",
)

@Serializable
data class GithubLicenseDto(
    @SerialName("spdx_id") val spdxId: String? = null,
    val name: String? = null,
)

object GithubApiFactory {
    fun create(baseUrl: String, json: Json): GithubApi {
        val client = OkHttpClient.Builder().build()
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        return retrofit.create(GithubApi::class.java)
    }
}
