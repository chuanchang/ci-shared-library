#!/usr/bin/env groovy

import groovy.json.JsonSlurperClassic
import groovy.json.JsonOutput
import java.time.Instant


/**
 * Library to parse CI_MESSAGE into a Map.
 *
 */
def parseMessage(String message) {
    def parsedMessage = new JsonSlurperClassic().parseText(message)
    return parsedMessage
}

/**
 * Check if the message is for a scratch build
 * @param message The CI_MESSAGE
 * @return boolean
 */
def checkScratch(String message) {
    def ciMessage = parseMessage(message)
    def request = ciMessage['info']['request']
    return (request.size() > 2 && request[2].containsKey('scratch'))
}

/**
 * Check if the message is targeted at $release
 * @param message The CI_MESSAGE
 * @param string The regex for release we are interested in
 * @return boolean
 */
def checkRelease(String message, String release_regex) {
    def ciMessage = parseMessage(message)
    def request = ciMessage['info']['request'][1]
    return (request.matches(release_regex))
}

/**
 * Library to send message
 * @param msgProps - Message Properties - empty string for fedmsg
 * @param msgContent - Message content in map form
 * @return
 */
def sendMessage(String msgTopic, String msgProps, String msgContent) {

    retry(10) {
        try {
            // 1 minute should be more than enough time to send the topic msg
            timeout(1) {
                try {
                    // Send message and return SendResult
                    sendResult = sendCIMessage messageContent: msgContent,
                            messageProperties: msgProps,
                            messageType: 'Custom',
                            overrides: [topic: msgTopic],
                            failOnError: true,
                            providerName: 'Red Hat UMB'
                    return sendResult
                } catch(e) {
                    throw e
                }
            }
        } catch(e) {
            echo "FAIL: Could not send message to Red Hat UMB"
            echo e.getMessage()
            sleep 30
            error e.getMessage()
        }
    }
}

/**
 * Library to send message
 * @param msgProps - Message Properties - empty string for fedmsg
 * @param msgContent - Message content in map form
 * @param msgAuditFile - File containing all past messages. It will get appended to.
 * @param fedmsgRetryCount number of times to keep trying.
 * @return
 */
def sendMessageWithAudit(String msgTopic, String msgProps, String msgContent, String msgAuditFile, fedmsgRetryCount) {
    // Get contents of auditFile
    auditContent = readJSON file: msgAuditFile.replace("\n", "\\n")

    // Send message and get handle on SendResult
    sendResult = sendMessage(msgTopic, msgProps, msgContent)

    String id = sendResult.getMessageId()
    String msg = sendResult.getMessageContent()

    auditContent[id] = msg

    // write to auditFile and archive
    writeJSON pretty: 4, file: msgAuditFile, json: auditContent

    archiveArtifacts allowEmptyArchive: false, artifacts: msgAuditFile

    trackMessage(id, fedmsgRetryCount)
}

/**
 * Initialize message audit file
 * @param auditFile audit file for messages
 * @return
 */
def initializeAuditFile(String auditFile) {
    // Ensure auditFile is available
    sh "rm -f ${auditFile}"
    String msgAuditFileDir = sh(script: "dirname ${auditFile}", returnStdout: true).trim()
    sh "mkdir -p ${msgAuditFileDir}"
    sh "touch ${auditFile}"
    sh "echo '{}' >> ${auditFile}"
}

/**
 * Check data grepper for presence of a message
 * @param messageID message ID to track.
 * @param retryCount number of times to keep trying.
 * @return
 */
def trackMessage(String messageID, int retryCount) {
    retry(retryCount) {
        echo "Checking datagrapper for presence of message..."
        def STATUSCODE = sh (returnStdout: true, script: """
            curl --insecure --silent --output /dev/null --write-out "%{http_code}" \'https://datagrepper.foobar.com/id?id=${messageID}&chrome=false&is_raw=false\'
        """).trim()
        // We only want to wait if there are 404 errors
        echo "${STATUSCODE}"
        if (STATUSCODE.equals("404")) {
            error("message not found on datagrepper...")
        }
        if (STATUSCODE.startsWith("5")) {
            echo("WARNING: internal datagrepper server error...")
        } else {
            echo "found!"
        }
    }
}

/**
 * Wrapper to parse json before injecting env variables
 * @param prefix
 * @param message
 * @return
 */
def flattenJSON(String prefix, String message) {
    def ciMessage = readJSON text: message.replace("\n", "\\n")
    injectCIMessage(prefix, ciMessage)
}

/**
 * Traverse a CI_MESSAGE with nested keys.
 * @param prefix
 * @param message
 * @return env map with all keys at top level
 */
def injectCIMessage(String prefix, def ciMessage) {
    ciMessage.each { key, value ->
        def new_key = key.replaceAll('-', '_')
        // readJSON uses JSON* and slurper uses LazyMap and ArrayList
        if (value instanceof groovy.json.internal.LazyMap || value instanceof net.sf.json.JSONObject) {
            injectCIMessage("${prefix}_${new_key}", value)
        } else if (value instanceof java.util.ArrayList || value instanceof net.sf.json.JSONArray) {
            // value was an array itself
            injectArray("${prefix}_${new_key}", value)
        } else {
            env."${prefix}_${new_key}" =
                value.toString().split('\n')[0].replaceAll('"', '\'')
        }
    }
}

/**
 * Inject array values
 * @param prefix
 * @param message
 * @return
 */
def injectArray(String prefix, def message) {
    message.eachWithIndex { value, index ->
        env."${prefix}_${index}" =
            value.toString().split('\n')[0].replaceAll('"', '\'')
    }
}

/**
 * @param request - the url that refers to the package
 * @param prefix - env prefix
 * @return
 */
def repoFromRequest(String request, String prefix) {

    try {
        def gitMatcher = request =~ /git.+?\/([a-z0-9A-Z_\-\+\.]+?)(?:\.git|\?|#).*/
        def buildMatcher = request =~ /(?:koji-shadow|cli-build).+?\/([a-zA-Z0-9\-_\+\.]+)-.*/
        def pkgMatcher = request =~ /^([a-zA-Z0-9\-_\+\.]+$)/
        def srpmMatcher = request =~ /.+?\/([a-zA-Z0-9\.\-_\+]+-[0-9a-zA-Z\.\_]+-[0-9\.].+).src.rpm/


        if (gitMatcher.matches()) {
            env."${prefix}_repo" = gitMatcher[0][1]
        } else if (srpmMatcher.matches()) {
            env."${prefix}_repo" = srpmMatcher[0][1]
        } else if (buildMatcher.matches()) {
            env."${prefix}_repo" = buildMatcher[0][1]
        } else if (pkgMatcher.matches()) {
            env."${prefix}_repo" = pkgMatcher[0][1]
        } else {
            throw new Exception("Invalid request url: ${request}")
        }
    } catch(e) {
        throw e
    }
}

/**
 * Set branch and $prefix_branch based on the candidate branch
 * This is meant to be run with a CI_MESSAGE from a build task
 * You should call flattenJSON on the CI_MESSAGE before using
 * this function
 * @param tag - The tag from the request field e.g. rhel-8.0.0-candidate
 * @param prefix - The prefix to add to the keys e.g. contra
 * @return
 */
def setBuildBranch(String tag, String prefix) {
    try {
        def tagMatcher = tag =~  /(?:.*-*)(rhel-([0-9]\.)*[0-9]).*/
        if (tagMatcher.matches()) {
            env."${prefix}_branch" = tagMatcher[0][1]
        } else {
            throw new Exception("Invalid build tag: ${tag}")
        }
    } catch(e) {
        throw new Exception('Something went wrong parsing branch', e)
    }
}

/**
 * Inject image name:tag, like ubi8-minimal:8.0-187
 * @param message
 * @return
 */
def injectImageNameTag(def message) {
    def objMessage = new groovy.json.JsonSlurper().parseText(message)
    env.name_tag = objMessage["info"]["result"]["repositories"].last().split("/").find { it.contains("ubi") }
}

/**
 * Get package name from UMB message.
 */
def getPackageName() {
    flattenJSON('ci', env.CI_MESSAGE)
    return env.ci_info_package_name
}

/**
 * Get package version from UMB message.
 */
def getPackageVersion() {
    flattenJSON('ci', env.CI_MESSAGE)
    return env.ci_info_version
}

/**
 * Get package NVR from UMB message.
 */
def getPackageNVR() {
    flattenJSON('ci', env.CI_MESSAGE)
    return env.ci_info_nvr
}

/**
 * Get module brew target from UMB message.
 */
def getModuleBrewTarget() {
    flattenJSON('ci', env.CI_MESSAGE)
    return env.ci_info_extra_typeinfo_module_content_koji_tag
}
