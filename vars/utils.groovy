#!/usr/bin/env groovy

import groovy.json.JsonSlurperClassic
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.time.Instant
import java.io.File
import java.util.regex.*
import java.util.ArrayList
import net.sf.json.JSONException
import org.apache.commons.collections.MultiHashMap


/**
 * Get URL list of packages according to specified NVR
 * @param nvr name, version, release, it looks like
           'buildah-1.15.1-2.module+el8.3.0+7843+7fef9496'
 * @param arch the default is x86_64
 * @param base_url the default base brew url is 
           'http://download-node-02.foobar.com/brewroot/packages/'
 * @return URL list of packages
 */

def getPackageURL(String nvr, String arch='x86_64',
    String base_url='http://download-node-02.foobar.com/brewroot/packages/') {
    if (nvr) {
        name = nvr.split('-')[0]
        def url = new URL(base_url+(nvr.replaceAll('-','/'))+"/${arch}/")
        def pkg_list = url.getText().findAll('"'+name+'.*rpm"')
        if (name == 'skopeo' && arch == 'x86_64') {
            pkg_list.add((url.getText().findAll('"containers-common'+'.*rpm"'))[0])
        }
        def packageUrlList = []
        def pkg_url
        pkg_list.each {
            pkg_url = url.toString()+(it.replace('"','')).toString()
            packageUrlList.add(pkg_url)
        }
        println "RPM packages URL: ${packageUrlList}"
        return packageUrlList
    }
}

/**
 * Run shell command
 * @param script Shell command string
 * @return status and output of shell command execution
 */
def runCommand(String script) {
    echo "[runCommand:script] ${script}"

    def stdoutFile = "rc.${BUILD_NUMBER}.out"    
    script = script + " > " + stdoutFile

    def res = [:]    
    res["exitCode"] = sh(returnStatus: true, script: script)    
    res["stdout"] = sh(returnStdout: true, script: "cat " + stdoutFile).trim()

    sh(returnStatus: true, script: "rm -f " + stdoutFile)

    echo "[runCommand:response] ${res}"    
    return res
}

/**
 * Get NVR(name, version and release of the RPM packages)
 * @param taskID The brew task ID
 * @return NVR
 */
def getNVR(String taskID) {
    sh(script: "curl --retry 10 --insecure https://brewweb.foobar.com/brew/taskinfo?taskID=${taskID} > taskinfoOutput.txt")
    env.NVR = sh(returnStdout: true, script: "cat taskinfoOutput.txt | grep '<th>Build</th><td>' | cut -d '>' -f 5 | cut -d '<' -f 1").trim()
    // no Build option for scratch build
    // so have to get it from info.request[0] if cannot get it from above script
    env.NVR = env.NVR ?: 'n/a'
    print env.NVR
    return "${NVR}"
}

/**
 * Get installed package NVR(name, version and release of the installed RPM package)
 * @param packageName The name of the installed package
 * @return NVR
 */
def getInstalledPackageNVR(String packageName) {
    res = runCommand("rpm -q ${packageName}")
    if (res["exitCode"] != 0) {
        println "Failed to get package NVR: " + res["stdout"]
        return ""
    }
    return res["stdout"]
}

/**
 * Get build URL from Jenkins environment.
 * @param stageMasterUrl the URL of the stage jenkins master
 */
def getBuildUrl(String stageMasterUrl="") {
    if(stageMasterUrl != "") {
        env.BUILD_URL = env.BUILD_URL.replaceAll(env.JENKINS_URL,stageMasterUrl)
    }
    return env.BUILD_URL
}

/**
 * Get jenkins URL from Jenkins environment.
 * @param stageMasterUrl the URL of the stage jenkins master
 */
def getJenkinsUrl(String stageMasterUrl="") {
    if(stageMasterUrl != "") {
        env.JENKINS_URL = stageMasterUrl
    }
    return env.JENKINS_URL
}

/**
 * Set Jenkins agent label
 * @param nvr the name, version and release of the RPM packages
 * @return agent label
 */
def setAgentLabel(String nvr) {
    println "nvr: " + nvr
    def agentLabel
    nvr = nvr.replaceAll(~'[.][0-9]+$','')

    switch(nvr) {
        case ~/.*el10/:
            agentLabel = "10.2"
            break;
        case ~/.*el10_1/:
            agentLabel = "10.1"
            break;
        case ~/.*el10_0/:
            agentLabel = "10.0"
            break;
        case ~/.*el9/:
            agentLabel = "9.8.0"
            break;
        case ~/.*el9_7/:
            agentLabel = "9.7.0"
            break;
        case ~/.*el9_6/:
            agentLabel = "9.6.0"
            break;
        case ~/.*el9_5/:
            agentLabel = "9.5.0"
            break;
        case ~/.*el9_4/:
            agentLabel = "9.4.0"
            break;
        case ~/.*el9_3/:
            agentLabel = "9.3.0"
            break;
        case ~/.*el9_2/:
            agentLabel = "9.2.0"
            break;
        case ~/.*el9_1/:
            agentLabel = "9.1.0"
            break;
        case ~/.*el9_0/:
            agentLabel = "9.0.0"
            break;
        case ~/81000/:
            agentLabel = "8.10.0"
            break;
        case ~/80900/:
            agentLabel = "8.9.0"
            break;
        case ~/80800/:
            agentLabel = "8.8.0"
            break;
        case ~/80700/:
            agentLabel = "8.7.0"
            break;
        case ~/80600/:
            agentLabel = "8.6.0"
            break;
        case ~/80500/:
            agentLabel = "8.5.0"
            break;
        case ~/80400/:
            agentLabel = "8.4.0"
            break;
        case ~/80301/:
            agentLabel = "8.3.1"
            break;
        case ~/80300/:
            agentLabel = "8.3.0"
            break;
        case ~/80201/:
            agentLabel = "8.2.1"
            break;
        case ~/80200/:
            agentLabel = "8.2.0"
            break;
        case ~/.*el7_9.*/:
            agentLabel = "7.9"
            break;
        case ~/.*el7_8.*/:
            agentLabel = "7.8"
            break;
        default:
            agentLabel = "9.8.0"
            break;
    }

    return agentLabel
}

/**
 * Get URL list of packages according to specified NVR
 * @param packageUrlList return value is the function getPackageURL()
 * @param enableExtraRepo enable extra yum repo, the default is true
 * @return boolean return true when installed packages successfully,
           otherwise, return false
 */
def installPackagesByURL(def packageUrlList=[], def enableExtraRepo=true) {
    def pkgs_url = ""
    def pkgs = ""
    println "enableExtraRepo = ${enableExtraRepo}"
    if (packageUrlList.isEmpty()) {
        println "Packages URL list is empty!!"
        return false
    }

    if (!packageUrlList[0].contains('src')) {
        packageUrlList.each {
            pkgs_url += " " + it
            rs = sh(returnStdout: true, script: "basename ${it}|sed -e 's/.x86_64.rpm//'").trim()
            //res = runCommand("basename ${it}|sed -e 's/.x86_64.rpm//'")
            pkgs += " " + rs
        }
    }

    println "Need to install packages: " + pkgs
    options = ""
    // the container related packages are in extras repository on RHEL-7
    if (pkgs.contains('el7') && enableExtraRepo) {
        options = "--enablerepo=rhel-7-server-extras-rpms --enablerepo=rhel-7-server-optional-rpms"
    }
    println "The current yum options: ${options}"

    res = runCommand("rpm -q ${pkgs}")
    if (res["exitCode"] == 0) {
        println "RPM packages are already installed: " + res["stdout"]
        return true
    }

    res = runCommand("/bin/bash -c 'sudo yum install ${options} -y ${pkgs_url}'")
    println "Debug: " + res["stdout"]

    res = runCommand("rpm -q ${pkgs}")
    if (res["exitCode"] != 0) {
        println "Failed to install packages: " + res["stdout"]
        return false
    }

    println "Succeed to install packages"
    return true
    
/*  the following codes will hit error like below
    No available YUM repository: yum: -c: line 0: unexpected EOF while looking for matching `"'
    yum: -c: line 1: syntax error: unexpected end of file

    cmd = "/bin/bash -c \"sudo yum install ${options} -y ${pkgs_url}\""
    println "Installation command: ${cmd}"
    def sout = new StringBuilder()
    def serr = new StringBuilder()

    try {
        def proc = cmd.execute()
        proc.consumeProcessOutput(sout, serr)
        proc.waitForProcessOutput()
        proc.waitForOrKill(360)
        if (!serr.toString().equals("")) {
            if (serr.indexOf('Nothing to do') && !serr.indexOf('Not root')) {
                println "RPM packages are already installed"
                return true
            }
            if (serr.indexOf('repository not found')){
                println "No available YUM repository: $serr"
                return false
            }
            if (!serr.indexOf('warning')) {
                println "Failed to install packages: $serr"
                return false
            }
            println "Debug: out>" + sout
            println "Debug: err>" + serr
            return false
        }
    } catch (GroovyRuntimeException gre) {
        println "Runtime exception: " + gre.getMessage()
        return false
    }

    // return value is zero if package is already installed on RHEL-8
    if (serr.indexOf('is already installed')) {
        println "RPM packages are already installed"
    } else {
        println "Succeed to install packages"
    }

    return true
*/
}

/**
 * Install RPM and source RPM packages according to triggering NVR
 * @param nvr name, version, release of RPM
 * @return boolean return true when installed packages successfully,
           otherwise, return false
 */
def installPackagesbyTriggerVersion(String nvr, def enableExtraRepo=true, def installSource=true, String srcRpmPath='/home/test') {
    def packageUrlList = getPackageURL(nvr)
    println "enableExtraRepo = ${enableExtraRepo}, installSource = ${installSource}"
    if (!installPackagesByURL(packageUrlList, enableExtraRepo)) {
        return false
    }

    if (!installSource) {
        return true
    } 

    def srcPackageUrlList = getPackageURL(nvr, "src")
    def srcPackageUrl = srcPackageUrlList[0]
    def srcPackageRpm = nvr + "." + "src.rpm"

    res = runCommand("curl -LO ${srcPackageUrl}")
    if (res['exitCode']) {
        return false
    }

    res = runCommand("rpm -ivh --prefix=${srcRpmPath} ${srcPackageRpm}")
    if (res['exitCode']) {
        return false
    }

    return true
}

/**
 * Build RPM packages
 * @param buildOption the default is '-bp'
 * @param buildPath the default is '/home/test/rpmbuild'
 * @return boolean return true when built packages successfully,
           otherwise, return false
 */
def buildRPMPackage(String buildOption='-bp', String buildPath='/home/test/rpmbuild') {
    // delete /home/test/rpmbuild/BUILD if it exists
    def dirs = new File("${buildPath}/BUILD")
    if (dirs.exists()) {
        // ignore return value check, it's not critical if the command is failure
        dirs.deleteDir()
    }

    // rebuild source RPM, including related integration test cases
    res = runCommand("rpmbuild -bp ${buildPath}/SPECS/${env.JOB_BASE_NAME}.spec")
    if (res['exitCode']) {
        return false
    }

    return true
}

/**
 * Install Test Management Tool
 * @return boolean return true when installed packages successfully,
           otherwise, return false
 */
def installTMT() {
    res = runCommand("tmt --help")
    if (!res['exitCode']) {
        println "Test Management Tool is already installed on the host."
        return true
    }

    res = runCommand("sudo dnf install -y https://dl.fedoraproject.org/pub/epel/epel-release-latest-8.noarch.rpm")
    if (res['exitCode']) {
        println "Failed to install epel-release-latest-8.noarch!!"
        return false
    }

    res = runCommand("sudo dnf config-manager --set-enabled epel")
    if (res['exitCode']) {
        println "Failed to enable epel!!"
        return false
    }

    res = runCommand("sudo dnf install -y tmt-all")
    if (res['exitCode']) {
        println "Succeed to install tmt CLI."
        return false
    }

    res = runCommand("tmt --help")
    if (!res['exitCode']) {
        println "Test Management Tool is available on the host."
        return true
    } else {
        println "Test Management Tool isn't available on the host."
        return false
    }
}

/** 
 * Send email notification to specified person
 * @param subject the subject of mail
 * @param body    the body of mail
 * @param to      the receiver of mail
 * @param from    the default is foo@bar.com
 */
def sendNotify(String subject, String body, String to, String from='foo@bar.com')
{
    mail bcc: '', body: body, cc: '', from: from, replyTo: '', subject: subject, to: to
}

/**
 * Generate temprorary yum repo for container-tools according to specified release
 * @param moduleVersion the module release including name, release and version,
 *        it looks like container-tools:rhel8:8040020201116180656:59631bd5
 * @param arch the default is x86_64
 * @param liverServer the default is http://liver4.foobar.com:8200
 * @param yumRepoFile the default is /etc/yum.repos.d/module.repo
 * @return boolean return true when generated yum repo successfully,
           otherwise, return false
 */
def genContainerToolsYumRepo(String moduleVersion, String arch='x86_64',
    String liverServer='http://liver4.foobar.com:8200',
    String yumRepoFile='/etc/yum.repos.d/module.repo')
{
    res = runCommand("wget -O - '${liverServer}?arch=${arch}&module=${moduleVersion}' -O /tmp/module.repo")
    if (res['exitCode']) {
        println "Failed to download module yum repo path file: " + res["stdout"]
        return false
    }

    res = runCommand("/bin/bash -c 'sudo wget -i /tmp/module.repo -O ${yumRepoFile}'")
    if (res['exitCode']) {
        println "Failed to generate yum repo for ${moduleVersion}: " + res["stdout"]
        return false
    }

    return true
}

/**
 * Install container-tools packages according to specified release
 * @param brewTarget the module release including name, release and version,
 *        it looks like module-container-tools-rhel8-8040020210112130422-59631bd5,
 *        module-container-tools-2.0-8040020210112084720-59631bd5,
 *        module-container-tools-1.0-8040020210112082503-59631bd5
 * @param packages the default is empty string
 * @param installPath the default is /tmp/rpms
 * @return boolean return true when installed packages successfully,
           otherwise, return false
 */
def installPackagesByContainerToolsRelease(String brewTarget, String packages='',
    String installPath='/tmp/rpms',String pkgArch='x86_64', Boolean installSourceRPM=false)
{
    def pkglist = '/tmp/packagelist'

    // delete file and folder if it exists
    sh "rm -rf ${pkglist}; rm -rf ${installPath}*"

    if (packages.isEmpty()) {
        packages = "buildah conmon container-selinux containernetworking-plugins criu crun \
                    fuse-overlayfs libslirp oci-seccomp-bpf-hook podman python-podman-api \
                    runc skopeo containers-common slirp4netns toolbox udica"
    }

    dir(installPath) {
        sh label: '', script: "for i in ${packages}; do brew -q latest-build ${brewTarget} \$i| awk '{print \$1}' &>> packagelist ;done"
        sh label: '', script: "for i in `cat packagelist`; do brew download-build -a ${pkgArch} -a noarch -a src \$i;done"
        //if (pkgArch != "x86_64") {
        //    runCommand("/bin/bash -c 'sudo mv oci-seccomp-bpf-hook* /tmp'")
        //}
        res = runCommand("/bin/bash -c 'sudo yum -y install *${pkgArch}.rpm *noarch.rpm'")
        if (res['exitCode']) {
            println "Failed to install container-tools packages: " + res["stdout"]
            return false
        }

        if(installSourceRPM) {
            sh label: '', script: 'rpm -ivh *.src.rpm'
        }
        return true
    }
}

def installPackagesForRHEL9(String rpmNvr,String installPath='/tmp/rpms',
    String pkgArch='x86_64', Boolean installSourceRPM=false)
{
    rpmName = rpmNvr.split("-")[0]
    sh "rm -rf ${installPath}*"
    dir(installPath) {
        srcName = rpmNvr + ".src.rpm"
        bakName = srcName + ".bak"
        sh 'sudo yum -y install container-tools'
        result = runCommand("rpm -q ${rpmName}")
        if (result['exitCode'] == 0) {
            sh "sudo rpm -e --nodeps ${rpmName}"
        }
        sh "brew download-build -a ${pkgArch} -a noarch -a src ${rpmNvr}"
        sh "mv ${srcName} ${bakName}"
        res = runCommand("/bin/bash -c 'sudo yum -y install *.rpm'")
        if (res['exitCode']) {
            println "Failed to install container-tools packages: " + res["stdout"]
            return false
        }
        sh "mv ${bakName} ${srcName}"
        if(installSourceRPM) {
            sh label: '', script: 'rpm -ivh *.src.rpm'
        }
        return true
    }
}

/**
 * Install packages according to specified RPM NVR
 * @param rpmNvr RPM package NVR
 * @param installPath the default is '/tmp/rpms'
 * @param pkgArch RPM package arch, the default is 'x86_64'
 * @param noArch noarch RPM package, the default is 'false'
 * @param installSrcRPM install src RPM package, the default is 'false'
 * @return boolean return true when installed packages successfully,
           otherwise, return false
 */
def installPackagesByBrew(String rpmNvr,String installPath='/tmp/rpms',
    String pkgArch='x86_64', Boolean noArch=false,
    Boolean installSrcRPM=false)
{
    rpmName = ""
    if (rpmNvr.contains('devel')) {
        rpmName = rpmNvr.split("-")[1]
    } else {
        rpmName = rpmNvr.split("-")[0]
    }
    result = runCommand("rpm -q ${rpmName}")
    if (result['exitCode'] == 0) {
        return true
    }
    sh "rm -rf ${installPath}*"
    dir(installPath) {
        if(installSrcRPM) {
            if(noArch) {
                sh "brew download-build -a ${pkgArch} -a noarch -a src ${rpmNvr}"
                res = runCommand("/bin/bash -c 'sudo yum -y install *noarch.rpm'")
                if (res['exitCode']) {
                    println "Failed to install package: " + res["stdout"]
                    return false
                }
            } else {
                sh "brew download-build -a ${pkgArch} -a src ${rpmNvr}"
            }
            sh "rpm -ivh *.src.rpm"
        } else {
            sh "brew download-build -a ${pkgArch} ${rpmNvr}"
        }
        res = runCommand("/bin/bash -c 'sudo yum -y install *${pkgArch}.rpm'")
        if (res['exitCode']) {
            println "Failed to install '${rpmName}' package: " + res["stdout"]
            return false
        }
        return true
    }
}

/**
 * Install container-tools packages by module, if it doesn't work then
 * try install RPM packages by brew
 */
def installContainerToolsPackages() {
    def yum_repo = '/etc/yum.repos.d/module.repo'
    def releases = ci_info_name + ":" + ci_info_version + ":" + ci_info_release.replaceAll("\\.",":")
    def brewTarget = "module-" + ci_info_name + "-" + ci_info_version + "-" +  ci_info_release.replaceAll("\\.","-")
    println "The release of ${ci_info_name}:" + releases
    println "The current brew targets:" +  brewTarget
    // it needs to reboot jenkins agent for applying new kernel, but it will
    // break current stage/build flow w/o checkpoint support in the jenkins
    println "Make sure the latest packages are installed on the system ..."
    runCommand("/bin/bash -c 'sudo yum -y update'")
    // the container-tools:latest module doesn't work well now
    if(genContainerToolsYumRepo(releases)) {
        sh("/bin/bash -c 'sudo cat ${yum_repo}'")
        version_list = ['latest', 'rhel8', '3.0', '2.0', '1.0']
        version_list.each {
            if(ci_info_version != it) {
                res = runCommand("/bin/bash -c 'sudo yum module list --enabled|grep container-tools|grep ${it}'")
                if (!res['exitCode']) {
                    sh("/bin/bash -c 'sudo yum -y module reset container-tools:${it}'")
                }
            }
        }
        res = runCommand("/bin/bash -c 'sudo yum -y module enable ${ci_info_name}:${ci_info_version}'")
        if (res['exitCode']) {
            currentBuild.result = 'FAILURE'
            error("Failed to enable ${ci_info_name}:${ci_info_version}:  res['stdout']")
        }
        res = runCommand("/bin/bash -c 'sudo yum -y module install ${ci_info_name}:${ci_info_version}'")
        if (res['exitCode']) {
            // fix no default profiles for module
            if(!installPackagesByContainerToolsRelease(brewTarget)) {
                currentBuild.result = 'FAILURE'
                error("Failed to install packages of ${brewTarget}!")
            }
        }
    } else {
        if(!installPackagesByContainerToolsRelease(brewTarget)) {
            currentBuild.result = 'FAILURE'
            error("Failed to install packages of ${brewTarget}!")
        }
    }
}

/**
 * Remove installed container-tools packages
 * @param packages the default is empty string
 * @return boolean return true when removed packages successfully,
           otherwise, return false
 */
def removeInstalledContainerToolsPackages(String packages='')
{
    res = runCommand("/bin/bash -c 'sudo yum module list --installed|grep ${ci_info_name}|grep ${ci_info_version}'")
    if (!res['exitCode']) {
        res = runCommand("/bin/bash -c 'sudo yum -y module remove ${ci_info_name}:${ci_info_version}'")
        if (res['exitCode']) {
            println "Failed to remove container-tools module: " + res["stdout"]
            if (packages.isEmpty()) {
                packages = "buildah conmon container-selinux containernetworking-plugins criu crun fuse-overlayfs libslirp oci-seccomp-bpf-hook podman python-podman-api runc skopeo slirp4netns toolbox udica"
                res = runCommand("/bin/bash -c 'sudo yum -y remove ${packages}'")
                if (res['exitCode']) {
                    println "Failed to remove installed container-tools packages: " + res["stdout"]
                    return false
                }
            }
        }
    }

    res = runCommand("/bin/bash -c 'sudo yum module list --enabled|grep ${ci_info_name}|grep ${ci_info_version}'")
    if (!res['exitCode']) {
        // ignore error
        res = runCommand("/bin/bash -c 'sudo yum -y module reset ${ci_info_name}:${ci_info_version}'")
        if (res['exitCode']) {
            println "Failed to reset container-tools module: " + res["stdout"]
            return false
        }
    }

    return true
}

/**
 * Provision a VM instance based on existing template by openstackMachine,
   note that it only creates VM instance w/o connecting Jenkins agent,
   it is more useful for test resources rather than build agents   
 * @param template openstack VM template
 * @param credentials Jenkins private key of SSH for connecting slave
 *        the default value is 'e59ad0cf-ae8b-4094-a4c5-fbec045a7b9c'
 * @param cloudName openstack cloud name, default value is 'rhosd'
 * @return The IP address of privisioned VM
 * How to use?
   you need to call this function in script section of pipeline in jenkinsfile,
   it looks like this:
   @Library('ci-shared-library') _

   def vmIP
   def vm_template = "RHEL-8.3.0-x86_64-latest"

   pipeline {
       agent {...}
       stages {
           stage("...") {
               steps {
                   script {
                       vmIP = utils.provisionOpenstackVM(vm_template) 
 */
def provisionOpenstackVM(String template,
    String credentials='e59ad0cf-ae8b-4094-a4c5-fbec045a7b9c',
    String cloudName='rhosd') {
    // Embed imperative Jenkinsfile format into this declarative one
    script {
        // Run independent Openstack VM
        vm = openstackMachine cloud: "${cloudName}", template: "${template}"
        echo "Deploying target machine on IP address: ${vm.address}"

        def sshOpts = "-oConnectTimeout=15 -oStrictHostKeyChecking=no -oUserKnownHostsFile=/dev/null"
        withCredentials([sshUserPrivateKey(credentialsId: "${credentials}", keyFileVariable: 'keyFile', usernameVariable: 'username')]) {
            // Make sure SSH works
            timeout(300) {
                waitUntil {
                    sleep(10)
                    def rc = sh (
                        label: "Trying to make sure SSH works",
                        returnStatus: true,
                        script: "ssh $sshOpts -i ${keyFile} ${username}@${vm.address} 'cat /etc/os-release'"
                    )
                    echo "SSH result: $rc"
                    return rc == 0
                }
            }
       }
       return "${vm.address}"
   }
}

/**
 * Execute command inside Openstack VM created by openstackMachine
 * @param vmIP The IP address of VM instance
 * @param credentials Jenkins private key of SSH for connecting slave
 *        the default value is 'e59ad0cf-ae8b-4094-a4c5-fbec045a7b9c'
 * @param command Need to run command inside openstack VM instance
 * @return The result status of running command
 */
def runCommandInsideOpenstackSlave(String vmIP, String command,
    String credentials='e59ad0cf-ae8b-4094-a4c5-fbec045a7b9c') {
    script {
        def sshOpts = "-oConnectTimeout=15 -oStrictHostKeyChecking=no -oUserKnownHostsFile=/dev/null"
        withCredentials([sshUserPrivateKey(credentialsId: "${credentials}", keyFileVariable: 'keyFile', usernameVariable: 'username')]) {
            timeout(3600) {
                waitUntil {
                    def rc = sh (
                        label: "Run command inside openstack VM slave",
                        returnStatus: true,
                        script: "ssh $sshOpts -i ${keyFile} ${username}@${vm.address} ${command}"
                    )
                    echo "SSH result: $rc"
                    return rc == 0
                }
            }
         }   
    }   
}

/**
 * Given a template and a binding map, create the text from the template.
 *
 * @param templateText The text used to create the template
 * @param binding The map with the values to substitute in the template
 * @return text with the binding values substituted in the template
 */
private String transformTemplateIntoString(String templateText, Map binding) {
    String outputString = null
    try {
        def newTemplate = new groovy.text.GStringTemplateEngine().createTemplate(templateText)
        outputString = newTemplate.make(binding).toString()
    } catch (ex) {
        echo "Error trying to transform test results into string - ${ex}"
        throw ex
    }
    return outputString
}

/**
 * Return a string with the HTML style for titles in the result reports.
 */
private String getTitleStyle() {
    return """font-family: Courier;
    padding: 5px;
    background-color: #00008B;
    color: white;
    font-size: x-large;
    margin-bottom: 15px;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for sub-titles in the result reports.
 */
private String getSubTitleStyle() {
    return """font-family: Courier;
    padding: 5px;
    background-color: pink;
    color: white;
    font-size: large;
    margin-bottom: 15px;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

private String getWarningTitleStyle() {
    return """font-family: Courier;
    padding: 5px;
    background-color: yellow;
    color: black;
    font-size: x-large;
    margin-bottom: 15px;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for rules in the result reports.
 */
private String getRuleStyle() {
    return """padding: 5px;
    font-size: large;
    background-color: #00BFFF;
    color: white;
    margin-bottom: 15px;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for alerts in the result reports.
 */
private String getAlertStyle() {
    return """padding: 5px;
    background-color: #f44336;
    color: white;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for security alerts in the result reports.
 */
private String getSecurityAlertStyle() {
    return """padding: 5px;
    background-color: #f44336;
    color: white;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for OK alerts in the result reports.
 */
private String getOkAlertStyle() {
    return """padding: 5px;
    background-color: green;
    color: white;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for warning alerts in the result reports.
 */
private String getWarningAlertStyle() {
    return """padding: 5px;
    background-color: yellow;
    color: black;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for images under test in the result reports.
 */
private String getImageStyle() {
    return """font-family: Courier;
    padding: 5px;
    background-color: grey;
    color: white;
    font-size: large;
    margin-bottom: 15px;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for tables in the result reports.
 */
private String getTableStyle() {
    return "color: #333; font-family: Helvetica, Arial, sans-serif;"
}

/**
 * Return a string with the HTML style for table headers (TH) in the result reports.
 */
private String getThStyle() {
    return """white-space:nowrap; border: 1px solid;
    height: 30px;
    transition: all 0.3s;
    background: #DFDFDF;
    text-align: left;
    font-weight: bold;"""
}

/**
 * Return a string with the HTML style for table data cells (TD) in the result reports.
 */
private String getTdStyle() {
    return """white-space:nowrap; border: 1px solid;
    height: 30px;
    transition: all 0.3s;
    background: #FAFAFA;
    text-align: left;"""
}

/**
 * Return a string with the HTML style for names in the result reports.
 */
private String getNameStyle() {
    return getTdStyle() + """ color: blue;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for passed message text in the result reports.
 */
private String getPassedStyle() {
    return getTdStyle() + """ color: white;
    background-color: green;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for failed message text in the result reports.
 */
private String getFailedStyle() {
    return getTdStyle() + """ color: white;
    background-color: red;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for unstable message text in the result reports.
 */
private String getUnstableStyle() {
    return getTdStyle() + """ color: black;
    background-color: yellow;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Return a string with the HTML style for skipped message text in the result reports.
 */
private String getSkippedStyle() {
    return getTdStyle() + """ color: white;
    background-color: grey;
    font-weight: bold;
    font-family: Helvetica, Arial, sans-serif;"""
}

/**
 * Returns a string with the full html style for all class types
 */
private String getFullStyle() {
    Map<String, ?> binding = [:]
    binding.put("titleStyle", getTitleStyle())
    binding.put("subtitleStyle", getSubTitleStyle())
    binding.put("imageStyle", getImageStyle())
    binding.put("thStyle", getThStyle())
    binding.put("tdStyle", getTdStyle())
    binding.put("tableStyle", getTableStyle())
    binding.put("failedStyle", getFailedStyle())
    binding.put("passedStyle", getPassedStyle())
    binding.put("unstableStyle", getUnstableStyle())
    binding.put("skippedStyle", getSkippedStyle())
    binding.put("nameStyle", getNameStyle())
    binding.put("ruleStyle", getRuleStyle())
    binding.put("alertStyle", getAlertStyle())
    binding.put("okAlertStyle", getOkAlertStyle())
    binding.put("warningAlertStyle", getWarningAlertStyle())
    binding.put("securityAlertStyle", getSecurityAlertStyle())

    def gpath = '''
<style>
table {<%= tableStyle %>}
th {<%= thStyle %>}
td {<%= tdStyle %>}

.title {<%= titleStyle %>}
.subtitle {<%= subtitleStyle %>}
.image {<%= imageStyle %>}
.failed {<%= failedStyle %>}
.passed {<%= passedStyle %>}
.unstable {<%= unstableStyle %>}
.skipped {<%= skippedStyle %>}
.warning {<%= warningAlertStyle %>}
.name {<%= nameStyle %>}
.rule {<%= ruleStyle %>}
.alert {<%= alertStyle %>}
.okAlert {<%= okAlertStyle %>}
.warningAlert {<%= warningAlertStyle %>}
.securityAlert {<%= securityAlertStyle %>}
</style>
'''
    return transformTemplateIntoString(gpath, binding)
}

/**
 * Transform test results into text formatted for use in an email message (HTML).
 *
 * @param packageName Package under test.
 * @param packageNVR Package Name-Version-Release.
 * @param testReportUrl URL of test report.
 * @param jenkinsUrl Jenkins URL.
 * @param resultStatus Status of test result; by default not set.
 * @param testTypes Types of test; by default not set.
 * @param qeContacts QE Team Contacts for an email; by default not set.
 * @param productName Product name in human readable format; by default not set.
 * @return HTML for the body of an email
 */
def transformTestResults(
    String packageName,
    String packageNVR,
    String testReportUrl,
    String jenkinsUrl,
    String resultStatus = "",
    String testTypes = "",
    String qeContacts = "",
    String productName = ""
) {
    if (resultStatus == "") {
        resultStatus = currentBuild.currentResult
    }

    if (testTypes == "") {
        testTypes = "Sanity"
    }

    if (qeContacts == "") {
        qeContacts = "foo@bar.com"
    }

    if (productName == "") {
        productName = "Red Hat Enterprise Linux"
    }


    String titleText = "${testTypes} Tests Results"

    Map<String, ?> binding = [:]
    binding.put("titleText", titleText)
    binding.put("style", getFullStyle())

    binding.put("productName", productName)
    binding.put("packageName", packageName)
    binding.put("packageNVR", packageNVR)
    binding.put("testReportUrl", testReportUrl)
    binding.put("resultStatus", resultStatus)
    binding.put("jenkinsUrl", jenkinsUrl)
    binding.put("qeContacts", qeContacts)
    binding.put("overallStatus", resultStatus)

    def gpath = '''
<html>
<head>
<%= style %>
</head>
<body>
<div class="title"><%= titleText %></div>

<table>
    <tr>
<th>Product</th>\n
<td><%= productName  %></td>\n
    </tr>
<th>Package under test</th>\n
<td><%= packageName  %></td>\n
    </tr>
    <tr>
<th>Package NVR</th>\n
<td><%= packageNVR %></td>\n
    </tr>
    <tr>
<th>${titleText}</th>\\n
<% if (overallStatus == 'SUCCESS') out << '<td class="passed">' + resultStatus + '</td>' else out << '' %>
<% if (overallStatus == 'FAILURE') out << '<td class="failed">' + resultStatus + '</td>' else out << '' %>
<% if (overallStatus == 'UNSTABLE' || overallStatus == 'ABORTED' || overallStatus == 'NOT_BUILT') out << '<td class="unstable">' + resultStatus + '</td>' else out << '' %>
    </tr>
    <tr>
<th>Test Result Log</th>\n
<td><a href="<%= testReportUrl %>"><%= testReportUrl %></a></td>\n
    </tr>
    <tr>
<th>QE Team Contacts</th>\n
<td><%= qeContacts %></td>\n
    </tr>
    <tr>
</table>

<b>(Sent from <a href="<%= jenkinsUrl  %>"><%= jenkinsUrl  %></a>)</b>

</body>
</html>
'''

    return transformTemplateIntoString(gpath, binding)
}

/**
 * Send emails to the appropriate audience with the test results.
 *
 * @param resultNVRUnderTest the nvr of the container package being tested.
 * @param testReport the parsed test results.
 * @param qeContacts email recipients; by default not set.
 * @param resultProductName the name of the product being tested; by default not set.
 * @param subjectPrefix prefix string for email subject; by default not set.
 * @param subjectSuffix additional string appended to email subject; by default not set.
 */
def sendTestResultEmails(
    String resultNVRUnderTest,
    String testReport,
    String qeContacts = "",
    String buildStatus = "",
    String resultProductName = "",
    String subjectPrefix = "",
    String subjectSuffix = ""
) {
    if (buildStatus == "") {
        buildStatus = currentBuild.currentResult
    }

    def emailSenders = "foo@bar.com"
    if(qeContacts == "") {
        qeContacts = emailSenders
    }

    if (resultProductName == "") {
        resultProductName = "RHEL"
    }

    if (subjectPrefix == "") {
        subjectPrefix = "[container-runtime-qe-ci]"
    }

    retry(10) {
        echo "Sending an email to " + qeContacts
        mail from: emailSenders,
            to: qeContacts,
            replyTo: '',
            cc: '',
            bcc: '',
            mimeType: 'text/html',
            subject: subjectPrefix + " (${buildStatus}) " +
                "(${resultProductName}: ${resultNVRUnderTest}) Results (${currentBuild.id})${subjectSuffix}",
            body: testReport
    }

    writeFile file: 'container-tools-test-report.html', text: testReport
    archiveArtifacts allowEmptyArchive: true, artifacts: 'container-tools-test-report.html'
}

/**
 * Send emails to the appropriate audience with the test results.
 *
 * @param packageName the name of the container package being tested.
 * @param packageNVR the nvr of the container package being tested; by default not set.
 * @param moduleNVR the nvr of the container-tools module being tested; by default not set.
 * @param stageMasterUrl the URL of the stage jenkins master; by default not set
 * @param qeContacts email recipients, ; by default not set.
 * @param testTypes Types of test; by default not set.
 * @param testReportUrl URL of test report; by default not set.
 * @param jenkinsUrl Jenkins URL; by default not set.
 * @param productName the name of the product being tested; by default not set.
 * @param resultStatus Status of test result; by default not set.
 * @param subjectPrefix prefix string for email subject; by default not set.
 * @param subjectSuffix additional string appended to email subject; by default not set.
 */
def sendTestReportEmails(
    String packageName,
    String packageNVR = "",
    String moduleNVR = "",
    String stageMasterUrl = "",
    String qeContacts = "",
    String testTypes = "",
    String testReportUrl = "",
    String jenkinsUrl = "",
    String productName = "",
    String resultStatus = "",
    String subjectPrefix = "",
    String subjectSuffix = ""
) {
    if (packageNVR == "") {
        packageNVR = getInstalledPackageNVR(packageName)
    }

    if (moduleNVR != "") {
        packageNVR = packageNVR + "(${moduleNVR})"
    }

    testReportUrl = getBuildUrl(stageMasterUrl)
    jenkinsUrl = getJenkinsUrl(stageMasterUrl)

    def transformedTestResults = transformTestResults(
        packageName,
        packageNVR,
        testReportUrl,
        jenkinsUrl,
        resultStatus,
        testTypes,
        qeContacts,
        productName
    )

    sendTestResultEmails(
        packageNVR,
        transformedTestResults,
        qeContacts,
        resultStatus,
        productName,
        subjectPrefix,
        subjectSuffix
    )
}

/**
 * Execute runc stable tests
 * @param root_mode Root user mode, including rootless and rootful,
 *        the 'rootless' mode is by default
 * @param bats_opts Bats command options
 * @param cve_test Running CVE tests, the false is by default
 * @param tc_path The path of runc integration tests,
 *        the 'tests/integration' is by default
 */
def runcStableTest(String bats_opts='',
    String root_mode='rootless',
    Boolean cve_test=false,
    String tc_path='.',
    String log_file='/tmp/stdout.out') {

    // Default return non-zero value
    def status = 1

    if(root_mode == "rootless") {
        SUDO = ""
    } else {
        SUDO = "sudo"
    }

    if(bats_opts=="") {
        bats_opts = "-t --output /tmp --report-formatter junit"
    }

    runc_symbolic_link = "${env.RUNC_PATH}/runc"
    
    res = runCommand("readlink ${runc_symbolic_link}")
    if (res['exitCode']) {
        res = runCommand("ln -s /usr/bin/runc ${runc_symbolic_link}")
        if (res['exitCode']) {
            return res['exitCode']
        }
    }

    def go_mod = new File("${env.RUNC_PATH}/go.mod")
    if (!go_mod.exists()) {
        res = runCommand("curl -LO --retry 3 --insecure https://raw.githubusercontent.com/opencontainers/runc/master/go.mod")
        if (res['exitCode']) {
            return res['exitCode']
        }
    }

    println "Current root user mode: ${root_mode}"
    println "Enabled CVE tests: ${cve_test}"

    res = runCommand("ls $tc_path/*.bats")
    if (res['exitCode']) {
        tc_path = "./"
    }

    if (!cve_test) {
        status = sh(returnStatus:true, script: "script -e -c '${SUDO} bats ${bats_opts} ${tc_path} | tee ${log_file}'")
        println "The command return status: " + status
        output = readFile(log_file).trim()
        if (status == 0) {
            println "Tests Success\n" + output
        } else {
            println "Tests Failure\n" + output
        }
    }

    if (cve_test) {
        status = sh(returnStatus: true, script: "script -e -c '${SUDO} bats ${bats_opts} ${tc_path}/cve/cve.bats | tee ${log_file}'")
        println "The command return status: " + status
        output = readFile(log_file).trim()
        if (status == 0) {
            println "Tests Success\n" + output
        } else {
            println "Tests Failure\n" + output
        }
    }

    return status
}

/**
 * Execute crun stable tests
 * @param root_mode Root user mode, including rootless and rootful,
 *        the default is 'rootless' mode
 * @param config_option Configure option, the default is '--disable-systemd'
 * @param cve_test Running CVE tests, the default is 'no'
 */
def crunStableTest(String root_mode='rootless',
    String config_option='--disable-systemd',
    String cve_test='no') {

    // Default return non-zero value
    def status = 1

    if(root_mode == "rootless") {
        SUDO = ""
    } else {
        SUDO = "sudo"
    }

    println "the path of libocispec: ${env.CRUN_PATH}/libocispec"
    // the following codes don't work
    //def libocispec_folder = new File("${env.CRUN_PATH}/libocispec")
    //if (!libocispec_folder.exists()) {
    res = runCommand("ls ${env.CRUN_PATH}/libocispec")
    if(res['exitCode']) {
        res = runCommand("git clone --recursive https://github.com/containers/libocispec")
        if (res['exitCode']) {
            println "Failed to clone libocispec recursively: " + res["stdout"]
            return res['exitCode']
        }
    }

    res = runCommand("./autogen.sh && ./configure ${config_option} && make all")
    if (res['exitCode']) {
        println "Failed to compile crun: " + res["stdout"]
        return res['exitCode']
    }

    crun_binary = "${env.CRUN_PATH}/crun"
    
    res = runCommand("${SUDO} rm -rf ${crun_binary}")
    println "Failed to compile crun: " + res["stdout"]

    res = runCommand("${SUDO} ln -s /usr/bin/crun ${crun_binary}")
    if (res['exitCode']) {
        println "Failed to make soft link for crun binary: " + res["stdout"]
        return res['exitCode']
    }

    def outfile = '/tmp/stdout.out'


    println "Current root user mode: ${root_mode}"
    println "Enabled CVE tests: ${cve_test}"

    if (cve_test == "no") {
        status = sh(returnStatus:true, script: "script -e -c '${SUDO} make check-TESTS > ${outfile} 2>&1'")
        println "The command return status: " + status
        output = readFile(outfile).trim()
        if (status == 0) {
            println "Tests Success\n" + output
        } else {
            println "Tests Failure\n" + output
        }
    }

    def test_log = new File("${env.CRUN_PATH}/test-suite.log")
    if (status && test_log.exists()) {
        res = runCommand("cat ${env.CRUN_PATH}/test-suite.log")
        if (res['exitCode']) {
            return res['exitCode']
        }
    }

    return status
}

/**
 * Clean up workspace and installed packages
 */
def tearDown() {
    // clean up workspace
    cleanWs()
    // clean up tmp directory
    dir("${workspace}@tmp") {
        deleteDir()
    }
    // clean up script directory
    dir("${workspace}@script") {
        deleteDir()
    }
}

def getDefaultTimeout() {
    return 240
}

/**
 * Return time string and it looks like this '20220714_150453'
 */
def getTimeString() {
    randomInt=Math.random()*1000000
    randomStr=randomInt.toInteger().toString()
    timestamp=new Date().format('yyyyMMdd_HHmmss')
    return timestamp + "_" + randomStr
}

/**
 * Get OS version and it looks like 'RHEL-8.7.0-20220719.0'
 */
def getOSVersion() {
    return env.BEAKER_JOB_WHITEBOARD.split(" ")[-2]
}

/**
 * Import test results from CI to ReportPortal v5 instance
 * @param test_results_file_name A file name of test results w/o zip suffix
 * @param test_results_xml_path The path of test results with Junit format
 * @param project The project name
 * @param content_type_data_header Parameter content type of data
 * @param accept_header Accept header
 * @param auth_header Authorization header
 * @param api_endpoint API entry points
 */
def importResultsToRP5(
    String test_results_file_name,
    String test_results_xml_path,
    String project="system_tests",
    String content_type_data_header = "Content-Type: multipart/form-data",
    String accept_header = "Accept: application/json",
    String auth_header = "Authorization: bearer ebe0cb1f-a60f-4ed0-af33-0f14fc6c3f31",
    String api_endpoint = "https://reportportal-container-tools-qe.apps.ocp-c1.foobar.com/api/v1"
    ) {
    if (!test_results_file_name) {
        println "Error: please give a name for test results then will compress it with zip format!"
        return ""
    }

    if (!test_results_xml_path) {
        println "Error: please provide file path of test results with xml format!"
        return ""
    }

    def res = runCommand("mkdir -p ${test_results_file_name}")
    if (res["exitCode"] != 0) {
        println "Failed to create directory: " + res["stdout"]
        return ""
    }

    res = runCommand("cp ${test_results_xml_path} ${test_results_file_name}")
    if (res["exitCode"] != 0) {
        println "Failed to copy test results: " + res["stdout"]
        return ""
    }

    // compress test results file
    res = runCommand("zip -r ${test_results_file_name}.zip ${test_results_file_name}")
    if (res["exitCode"] != 0) {
        println "Failed to compress test results: " + res["stdout"]
        return ""
    }

    // import test results with zip format into Report Portal
    import_cmd = "curl -k -X POST -H '${content_type_data_header}' -H '${accept_header}' -H '${auth_header}' -F 'file=@${test_results_file_name}.zip' '${api_endpoint}/${project}/launch/import'"
    res = runCommand("${import_cmd}")
    if (res["exitCode"] != 0) {
        println "Failed to import test results: " + res["stdout"]
        return ""
    }
    println "Succeed to import test results: " + res["stdout"]
    return res["stdout"]
}

/**
 * Return uuid from string
 * @param messages To match uuid from messages
 */
def getUuidFromString(String messages) {
    // get launch uuid
    String uuid = ""
    def uuid_regex = "\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}"
    def pairRegex = Pattern.compile(uuid_regex)
    def matcher = pairRegex.matcher(messages)
    while (matcher.find()) {
        uuid = matcher.group(0);
    }

    if (!uuid) {
        println "Failed to get uuid: " + uuid
        return uuid
    }

    println "The current uuid: " + uuid
    return uuid
}

/**
 * Return Launch ID
 * @param uuid The launch UUID
 * @param project The project name
 * @param auth_header Authorization header
 * @param api_endpoint API entry points
 */
def getLaunchId(
    String uuid="",
    String project="system_tests",
    String auth_header = "Authorization: bearer ebe0cb1f-a60f-4ed0-af33-0f14fc6c3f31",
    String api_endpoint = "https://reportportal-container-tools-qe.apps.ocp-c1.foobar.com/api/v1"
    ) {
    if (!uuid) {
        println "Error: please provide launch uuid!!"
        return ""
    }

    def launch_json = "/tmp/launch.json"
    // get launch id
    def proc = ["sh", "-c", "curl -k '${api_endpoint}/${project}/launch/${uuid}' -H '${auth_header}' > ${launch_json}"].execute()
    proc.waitFor()
    // The shell pipe doesn't always work for all of groovy version
    // def proc = ["sh", "-c", "curl -k '${api_endpoint}/${project}/launch/${uuid}' -H '${auth_header}' > /tmp/1p"].execute()

    def jsonSlurper = new JsonSlurper()
    def launch = jsonSlurper.parse(new File(launch_json))
    println "The current launch: " + launch
    if (launch) {
        println "The launch id: " + launch.id
        return launch.id
    } else {
        return ""
    }
}

/**
 * Update launch attributes
 * @param launch_id The launch ID
 * @param launch_attributes Need to update launch attributes
 * @param project The project name
 * @param content_type_json_header Parameter content type of json
 * @param auth_header Authorization header
 * @param api_endpoint API entry points
 */
def updateLaunchAttributes(
    Integer launch_id,
    def launch_attributes,
    String project="system_tests",
    String content_type_json_header = "Content-Type: application/json",
    String auth_header = "Authorization: bearer ebe0cb1f-a60f-4ed0-af33-0f14fc6c3f31",
    String api_endpoint = "https://reportportal-container-tools-qe.foobar.com/api/v1"
    ) {
    if (!launch_id) {
        println "Error: please provide launch id!!"
        return 1
    }

    if (!launch_attributes || launch_attributes.isEmpty()) {
        println "Error: please provide launch attributes need to be updated!!"
        return 1
    }

    println "The attributes for the update: " + launch_attributes

    attr_list = []
    launch_attributes.each { k,v -> attr_list.add("{\"key\":\"$k\",\"value\":\"$v\"}") }

    cmd = "curl -k -X PUT '${api_endpoint}/${project}/launch/${launch_id}/update' -H  'accept: /' -H  '${content_type_json_header}' -H '${auth_header}' -d '{\"attributes\":${attr_list}}'"
    println "The command for updating launch attributes: " + cmd
    res = runCommand("${cmd}")
    if (res["exitCode"] != 0) {
        println "Failed to update attributes: " + res["stdout"]
        return 1
    }

    println "Succeed to update launch attributes."
    return 0
}

/**
 * Dummy function
 */

def dummyFunc(Integer launch_id,def launch_attributes) {
    println "This is dummy function."
    println "launch id: ${launch_id}, launch attributes: ${launch_attributes}."
}

/**
 * Upload test results from CI to our ReportPortal v5 instance
 * @param test_results_file_name A file name of test results w/o zip suffix
 * @param test_results_xml_path The path of test results with Junit format
 * @param launch_attributes Need to update launch attributes
 * @param project The project name
 * @param content_type_data_header Parameter content type of data
 * @param content_type_json_header Parameter content type of json
 * @param accept_header Accept header
 * @param auth_header Authorization header
 * @param api_endpoint API entry points
 */
def uploadTestResultsToRP5(
    String test_results_file_name,
    String test_results_xml_path,
    def launch_attributes,
    String project="system_tests",
    String content_type_data_header = "Content-Type: multipart/form-data",
    String content_type_json_header = "Content-Type: application/json",
    String accept_header = "Accept: application/json",
    String auth_header = "Authorization: bearer ebe0cb1f-a60f-4ed0-af33-0f14fc6c3f31",
    String api_endpoint = "https://reportportal-container-tools-qe.foobar.com/api/v1") {

    // import test results with zip format into Report Portal
    String msg = importResultsToRP5(test_results_file_name, test_results_xml_path, project)
    if (!msg) {
        println "Failed to import test results: " + res["stdout"]
        return 1
    }

    // get launch uuid
    uuid = getUuidFromString(msg)
    if (!uuid) {
        println "Failed to get launch uuid: " + uuid
        return 1
    }

    // get launch id
    launch_id = getLaunchId(uuid, project)
    if (!launch_id) {
        println "Failed to get launch id: " + launch_id
        return 1
    }

    println "The current launch attributes: <${launch_attributes}>"

    // update launch attributes
    def ret = updateLaunchAttributes(launch_id, launch_attributes, project)
    if (ret) {
        println "Failed to update attributes: " + ret
        return 1
    }

    return 0
}

/**
 * Write Testing Farm API token to specified file
 * @param write_to_file A file name for writing Testing Farm API Token
 * @return status of shell command execution
 */

def writeTestingFarmAPITokenToFile(String write_to_file) {
    withCredentials([string(credentialsId: 'testing-farm-api-token' , variable: 'TESTING_FARM_API_TOKEN')]) {
        sh(script: """  echo 'export TESTING_FARM_API_TOKEN=${TESTING_FARM_API_TOKEN}' >> ${write_to_file} """, returnStdout: true)
        env.TESTING_FARM_API_TOKEN="${TESTING_FARM_API_TOKEN}"
    }
    res = runCommand("grep TESTING_FARM_API_TOKEN=${TESTING_FARM_API_TOKEN} ${write_to_file}")
    if (res["exitCode"] != 0) {
        println "Failed to write Testing Farm API token to ${write_to_file}: " + res["stdout"]
        return res['exitCode']
    }
    return res['exitCode']
}

/**
 * Install Testing Farm CLI
 * @param install_path install Testing Farm to specified path, the /tmp is path by default
 * @return status of shell command execution
 */
def installTestingFarmCLI(def install_path='/tmp/testing-farm') {
    def testing_farm_cli_install = "curl -Lo ${install_path} https://gitlab.com/testing-farm/cli/-/raw/main/container/testing-farm"
    def chmod_cmd = "chmod a+x ${install_path}"
    println "Install Testing Farm command line tool: " + testing_farm_cli_install
    res = runCommand("${testing_farm_cli_install}")
    if (res["exitCode"] != 0) {
        println "Failed to install Testing Farm CLI: " + res["stdout"]
        return res['exitCode']
    }

    println "Make execute permission for Testing Farm: " + chmod_cmd
    res = runCommand("${chmod_cmd}")
    if (res["exitCode"] != 0) {
        println "Failed to add execute permission for Testing Farm: " + res["stdout"]
        return res['exitCode']
    }

    println "Install podman test dependency if the podman doesn't exist on the local"
    res = runCommand("command -v podman")
    if (res["exitCode"] != 0) {
        rst = runCommand("yum install -y podman")
        if (rst["exitCode"] != 0) {
            println "Failed to install podman test dependency: " + res["stdout"]
            return res['exitCode']
        }
    }

    println "Print current Testing Farm version"
    res = runCommand("${install_path} version")
    if (res["exitCode"] != 0) {
        println "Failed to get Testing Farm version: " + res["stdout"]
        return res['exitCode']
    }

    println "Succeed to install ${install_path}."
    return res['exitCode']
}

/**
 * Run tests using the Testing Farm CLI
 * @param git_url URL of the GIT repository to test
 * @param git_ref GIT ref or branch to test
 * @param test_plan Select plans to be executed
 * @param test_compose Compose used to provision system-under-test
 * @param test_arch Hardware platforms of the system to be provisioned, [default: x86_64]
 * @param bashrc_path the file path of .bashrc
 * @param testing_farm_binary Authorization header
 * @return status of shell command execution
 */
def runTestsUsingTestingFarmCLI(
    String git_url,
    String git_ref,
    String test_plan,
    String test_compose,
    String test_arch = "x86_64",
    String bashrc_path = "~/.bashrc",
    String testing_farm_binary = "/tmp/testing-farm"
    ) {
    if (!git_url) {
        println "Error: please provide URL of the GIT repository to test!"
        return 1
    }
    if (!git_ref) {
        println "Error: please provide GIT ref or branch to test!"
        return 1
    }
    if (!test_plan) {
        println "Error: please provide plans to be executed!"
        return 1
    }
    if (!test_compose) {
        println "Error: please provide compose used to provision system-under-test!"
        return 1
    }
    println "Run tests using the Testing Farm ..."
    cmd = "source ${bashrc_path} && ${testing_farm_binary} request --arch ${test_arch} --compose ${test_compose} --git-url ${git_url} --git-ref ${git_ref} --plan ${test_plan}"
    res = runCommand(cmd)
    if (res["exitCode"] != 0) {
        println "Failed to run tests using the Testing Farm CLI: " + res["stdout"]
        return res['exitCode']
    }

    println "Succeed to run tests."
    return res['exitCode']
}
