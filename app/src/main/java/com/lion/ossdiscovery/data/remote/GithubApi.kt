package com.lion.ossdiscovery.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

interface GithubApi {
    @GET("repos/{owner}/{repo}")
    suspend fun getRepository(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
    ): GithubRepoDto

    @GET("search/repositories")
    suspend fun searchRepositories(
        @Query("q") query: String,
        @Query("sort") sort: String = "stars",
        @Query("order") order: String = "desc",
        @Query("per_page") perPage: Int = 100,
        @Query("page") page: Int = 1,
        @Header("If-None-Match") ifNoneMatch: String? = null,
    ): Response<GithubSearchResponseDto>

    @GET("repos/{owner}/{repo}/readme")
    suspend fun getReadme(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Header("Accept") accept: String = "application/vnd.github.raw+json",
        @Header("If-None-Match") ifNoneMatch: String? = null,
    ): Response<ResponseBody>
}

@Serializable
data class GithubSearchResponseDto(
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("incomplete_results") val incompleteResults: Boolean = false,
    val items: List<GithubRepoDto> = emptyList(),
)

@Serializable
data class GithubRepoDto(
    @SerialName("full_name") val fullName: String,
    val name: String,
    val owner: GithubOwnerDto? = null,
    val description: String? = null,
    @SerialName("stargazers_count") val stars: Int = 0,
    @SerialName("forks_count") val forks: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    val language: String? = null,
    val topics: List<String> = emptyList(),
    val license: GithubLicenseDto? = null,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val archived: Boolean = false,
    val fork: Boolean = false,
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
