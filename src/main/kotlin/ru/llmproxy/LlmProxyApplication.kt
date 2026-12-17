package ru.llmproxy

import org.springframework.boot.Banner
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import ru.llmproxy.service.AccountService
import java.io.File
import kotlin.system.exitProcess

@SpringBootApplication
@ConfigurationPropertiesScan
class LlmProxyApplication

fun main(args: Array<String>) {
    val command = args.firstOrNull()
    when (command) {
        null, "serve" -> {
            ensureDbDirectory(null)
            val rest = if (command == "serve") args.drop(1).toTypedArray() else args
            runApplication<LlmProxyApplication>(*rest)
        }

        "init-db" -> runCli("init-db", args.drop(1))
        "create-account" -> runCli("create-account", args.drop(1))
        "--help", "-h", "help" -> printHelp()
        else -> {
            System.err.println("Unknown command: $command")
            printHelp()
            exitProcess(2)
        }
    }
}

private fun runCli(command: String, args: List<String>) {
    val options = parseOptions(args)
    val dbPath = options["db"]
    ensureDbDirectory(dbPath)
    val springArgs = mutableListOf<String>()
    if (!dbPath.isNullOrBlank()) {
        // принимаем как полный JDBC URL (postgresql/h2) или как путь к файлу H2
        val jdbcUrl = if (dbPath.startsWith("jdbc:")) dbPath else "jdbc:h2:file:$dbPath"
        springArgs += "--spring.datasource.url=$jdbcUrl"
    }
    val context = SpringApplicationBuilder(LlmProxyApplication::class.java)
        .web(WebApplicationType.NONE)
        .bannerMode(Banner.Mode.OFF)
        .logStartupInfo(false)
        .properties("logging.level.root=WARN")
        .run(*springArgs.toTypedArray())

    var exitCode = 0
    try {
        when (command) {
            "init-db" -> println("Database schema initialized")
            "create-account" -> {
                val login = options["login"]
                val role = options["role"]
                if (login.isNullOrEmpty() || role.isNullOrEmpty()) {
                    throw IllegalArgumentException(
                        "Usage: create-account --login <login> --role <developer|analyst> [--db <path>]"
                    )
                }
                val created = context.getBean(AccountService::class.java).createAccount(login, role)
                println("account_id=${created.id}")
                println("login=${created.login}")
                println("role=${created.role}")
                println("token=${created.token}")
                println("Save the token: it is shown once; only its SHA-256 hash is stored in the database.")
            }
        }
    } catch (e: Exception) {
        System.err.println("Error: " + (e.message ?: e.javaClass.simpleName))
        exitCode = 1
    } finally {
        context.close()
    }
    if (exitCode != 0) {
        exitProcess(exitCode)
    }
}

private fun ensureDbDirectory(explicitPath: String?) {
    // только для файловой H2; при PostgreSQL (LLM_PROXY_DB_URL задан) — пропускаем
    val dbUrl = System.getenv("LLM_PROXY_DB_URL")
    if (!dbUrl.isNullOrBlank() && !dbUrl.startsWith("jdbc:h2:")) return

    val path = explicitPath?.takeIf { it.isNotBlank() }
        ?: System.getenv("LLM_PROXY_DB_PATH")
        ?: "./data/llm_proxy"
    if (path.startsWith("jdbc:")) return
    File(path).parentFile?.mkdirs()
}

private fun parseOptions(args: List<String>): Map<String, String> {
    val result = mutableMapOf<String, String>()
    var i = 0
    while (i < args.size) {
        val arg = args[i]
        if (!arg.startsWith("--")) {
            i++
            continue
        }
        val withoutPrefix = arg.substring(2)
        val eq = withoutPrefix.indexOf('=')
        if (eq >= 0) {
            result[withoutPrefix.substring(0, eq)] = withoutPrefix.substring(eq + 1)
            i++
        } else if (i + 1 < args.size && !args[i + 1].startsWith("--")) {
            result[withoutPrefix] = args[i + 1]
            i += 2
        } else {
            result[withoutPrefix] = ""
            i++
        }
    }
    return result
}

private fun printHelp() {
    println(
        """
        llm-proxy — прокси запросов к корпоративной LLM с журналом метаданных
        Команды:
          serve                                   запустить API-сервер (по умолчанию)
          init-db [--db <path>]                   создать схему БД
          create-account --login <login> --role <developer|analyst> [--db <path>]
                                                  создать учётную запись и выпустить токен
        Переменные окружения: LLM_PROXY_DB_PATH, LLM_PROXY_BIND_HOST, LLM_PROXY_PORT,
          LLM_UPSTREAM_URL, LLM_UPSTREAM_API_KEY, LLM_UPSTREAM_TIMEOUT_S
        """.trimIndent()
    )
}
