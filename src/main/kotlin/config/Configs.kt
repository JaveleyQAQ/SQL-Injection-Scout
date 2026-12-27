package config

import java.util.Properties

class Configs {
    companion object {
        val INSTANCE = Configs()
    }

    var version: String
    var extensionName: String

    init {
        // 加载属性文件
        val properties = Properties()
        val stream = javaClass.getResourceAsStream("/gradle.properties")
        properties.load(stream)
        // 读取属性
        version = properties.getProperty("projectVersion", "unknown")
        extensionName = properties.getProperty("extensionName", "unknown")
    }

    var startUP: Boolean = true
    var isInScope: Boolean = true
    var proxy: Boolean = true
    var repeater: Boolean = true

    var nullCheck: Boolean = true
    var neverScanRegex: String = "(delete|del)"

    var randomCheckTimer: Long = 3000
    var fixedIntervalTime: Long = 300
    var scanTimeout: Long = 120000 // 单个请求扫描的最长等待时间(ms)

    var payloads: MutableList<String> = mutableListOf<String>(
        "åååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååååå",
        "'\"%df",
        "'''",
        "''''",
        "#{xx}",
        "#xx}",
        "sb'='\"=\"",
        "'",
        "\"",
        "\\",
        "`",
        "1'1",
        "1\"1",
        "' OR '1'='1",
        "' AND '1'='2",
        "'--",
        "';--",
    )

    val ERROR_SYNTAX: Array<String> = arrayOf(
        // MySQL
        """You have an error in your SQL syntax""",
        """SQL syntax.*?MySQL""",
        """MySQL server version for the right syntax to use""",
        """your MySQL server version""",
        """MySQLSyntaxErrorException""",
        """com\.mysql\.jdbc""",
        """com\.mysql\.cj\.jdbc""",
        """valid MySQL result""",
        """supplied argument is not a valid MySQL""",
        """MySqlClient""",
        """MySqlException""",
        """on MySQL result index""",
        """mysql_fetch_array\(\)""",
        """mysql_fetch_assoc\(\)""",
        """mysql_num_rows\(\)""",
        """mysql_query\(\)""",
        """Table '[^']+' doesn't exist""",
        """Unknown column""",
        """Column count doesn't match""",
        """Column count doesn't match value count at row""",

        // PostgreSQL
        """PG::SyntaxError:""",
        """org\.postgresql\.jdbc""",
        """PSQLException""",
        """valid PostgreSQL result""",
        """supplied argument is not a valid PostgreSQL result""",
        """PostgreSQL query failed:""",
        """pg_query\(\)\s*\[""",
        """pg_exec\(\)\s*\[""",
        """column "[^"]+" does not exist""",
        """syntax error at or near""",

        // SQL Server / Sybase
        """Incorrect syntax near""",
        """Unclosed quotation mark (before|after) the character string""",
        """Microsoft SQL Native Client error""",
        """ODBC SQL Server Driver""",
        """SQLServer JDBC Driver""",
        """\[SQLServer JDBC Driver\]""",
        """\[Macromedia\]\[SQLServer JDBC Driver\]""",
        """com\.microsoft\.sqlserver\.jdbc""",
        """com\.jnetdirect\.jsql""",
        """macromedia\.jdbc\.sqlserver""",
        """System\.Data\.SqlClient\.SqlException""",
        """System\.Data\.OleDb\.OleDbException""",
        """System\.Exception: SQL Execution Error""",
        """Microsoft OLE DB Provider for ODBC Drivers""",
        """Microsoft OLE DB Provider for SQL Server""",
        """\[Microsoft\]\[ODBC SQL Server Driver\]""",
        """\[SqlException""",
        """mssql_query\(\)""",
        """Sybase message:""",
        """Sybase message""",
        """SybSQLException""",

        // Oracle
        """ORA-\d{5}""",
        """PLS-\d{4}""",
        """Oracle error""",

        // Access
        """Microsoft Access""",
        """Access Database Engine""",
        """ODBC Microsoft Access""",
        """\[Microsoft\]\[ODBC Microsoft Access Driver\]""",
        """Microsoft JET Database Engine""",
        """ADODB\.Field \(?0x800A0BCD\)?""",
        """ADODB\.Recordset""",

        // DB2 / Informix / SQLite / Dameng
        """DB2 SQL error""",
        """internal error \[IBM\]\[CLI Driver\]\[DB2""",
        """\[CLI Driver\]""",
        """\[DM_QUERY_E_SYNTAX\]""",
        """com\.informix\.jdbc""",
        """<b>Warning</b>:\s+ibase_""",
        """SQLite error""",
        """SQLite3::""",
        """SQLITE_ERROR""",

        // 通用语法/驱动错误
        """Syntax error near""",
        """Syntax error in string in query expression""",
        """Syntax error in query expression""",
        """A Parser Error \(syntax error\)""",
        """has occurred in the vicinity of:""",
        """nearby:""",
        """the used select statements have different number of columns""",
        """An illegal character has been found in the statement""",
        """Unexpected end of command in statement""",
        """Procedure '[^']+' requires parameter""",
        """Data type mismatch in criteria expression""",
        """Dynamic Page Generation Error:""",
        """Dynamic SQL Error""",
        """Sintaxis incorrecta cerca de""",
        """java\.sql\.SQLSyntaxErrorException""",
        """java\.sql\.SQLException""",
        """Error SQL:""",
        """SQLSTATE=\d+""",
        """SQL error""",
        """Database error""",
        """SQL syntax""",

        // 中文错误提示
        """附近有语法错误""",
        """引号不完整""",
        """数据库出错""",
        """SQL语法错误""",
        """SQL语句错误""",
    )

    var maxAllowedParameterCount: Int = 50 // max allowed parameters
    var allowedMimeTypeMimeType: MutableList<String> = mutableListOf<String>("NONE", "HTML", "PLAIN_TEXT", "JSON", "XML", "YAML", "APPLICATION_UNKNOWN", "LEGACY_SER_AMF")
    var uninterestingType = mutableListOf("js", "js.map", "css", "css.map", "swf", "zip", "gz", "7zip", "war", "jar", "doc", "docx", "xls", "xlsx", "pdf", "exe", "dll", "png", "jpeg", "jpg", "bmp", "tif", "tiff", "gif", "webp", "svg", "ico", "m3u", "mp4", "m4a", "ogg", "aac", "flac", "mp3", "wav", "avi", "mov", "mpeg", "wmv", "webm", "woff", "woff2", "ttf")
    var heuristicWords: MutableList<String> = mutableListOf()
    var boringWords: MutableList<String> = mutableListOf(
        "HTTP Status 400 – Bad Request",
        "Failed to convert value of type ['\"]([^'\"]+)['\"]",
        "JSON parse error: Cannot deserialize",
        "\"error\": \"Bad Request\"",
        "Invalid input JSON",
        "\"code\":400",
        "无法解析请求参数",
        "无效的请求",
    )
    var ignoreParams: MutableList<String> = mutableListOf(
        "_t",
        "ts",
        "time",
        "timestamp",
        "requestId",
        "sign",
        "nonce"
    )
    var hiddenParams: MutableList<String> = mutableListOf(
        "desc",
        "order",
        "sort",
        "sortBy",
        "column",
        "field"
    )
    var nestedJsonParams: String = ""
}
