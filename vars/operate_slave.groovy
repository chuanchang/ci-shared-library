#!/usr/bin/env groovy

import hudson.model.*
import jenkins.model.*
import hudson.slaves.*
import hudson.slaves.EnvironmentVariablesNodeProperty.Entry
import hudson.plugins.sshslaves.verifiers.*


def addSlave(String fqdn, String slave_name) {
    SshHostKeyVerificationStrategy hostKeyVerificationStrategy = new NonVerifyingKeyVerificationStrategy()
    ComputerLauncher launcher = new hudson.plugins.sshslaves.SSHLauncher(
        fqdn,
        22, 
        "jenkins-beaker",// Credentials ID
        (String)null, // JVM Options           
        (String)null, // JavaPath
        (String)null, // Prefix Start Agent Command
        (String)null, // Suffix Start Agent Command
        (Integer)null, // Connection Timeout in Seconds
        (Integer)null, // Maximum Number of Retries
        (Integer)null, // The number of seconds to wait between retries
        hostKeyVerificationStrategy // Host Key Verification Strategy
) 
    // Define a "Permanent Agent"
    Slave agent = new DumbSlave(slave_name,"/home/test/",launcher)
    agent.nodeDescription = "This node is used for multiarch"
    agent.numExecutors = 1
    agent.labelString = "label-${slave_name}"
    agent.mode = Node.Mode.NORMAL
    agent.retentionStrategy = new RetentionStrategy.Always()

    Jenkins.instance.addNode(agent)
}

def removeSlave(ArrayList slave_list) {
    Jenkins.instance.nodes.each { node ->
        for (slave_name in slave_list) {
            if (node.name == slave_name) {
                println "Found the agent named ${slave_name} - deleting it"
                Jenkins.instance.removeNode(node)
            }
        }
    }
}

def runCommand(script) {    
    echo "[runCommand:script] ${script}"
    def stdoutFile = "rc.${BUILD_NUMBER}.out"    
    script = script + " > " + stdoutFile
    def res = [:]    
    res["exitCode"] = sh(returnStatus: true, script: script)    
    res["stdout"] = sh(returnStdout: true, script: "cat " + stdoutFile)
    sh(returnStatus: true, script: "rm -f " + stdoutFile)
    echo "[runCommand:response] ${res}"    
    return res
}

def waitUntilOnline(String slave_name) {
    sleep(40)
    Jenkins.instance.nodes.each { node ->
        if (node.name.equals(slave_name)) {
            computer=node.toComputer()
        }
    }
    for (int i = 0; i < 24; i++) {
        println "slave [${slave_name}] is launching, wait it online..."
        if (computer.isOnline()) {
            break
        }
        sleep(40)
    }
}

def getSlave(String slave_name,String time_str,String mod_nvr,String my_arch,String cgroup_version="cgroupv1") {
    def beaker_script = "request_vm_beaker.py"
    def beaker_job_base = "https://foobar.com/jobs/"
    def result_job_id = sh returnStdout: true ,script: "python3 ${beaker_script} submitjob ${time_str} ${my_arch} ${cgroup_version} ${mod_nvr}"   
    def job_id = result_job_id.trim()
    println "[${cgroup_version}]: job url is ${beaker_job_base}" + job_id[2..-1]
    sh "python3 ${beaker_script} checkstatus ${time_str} ${my_arch} ${cgroup_version} ${job_id}"
    def result_fqdn = sh returnStdout: true ,script: "python3 ${beaker_script} getfqdn ${time_str} ${my_arch} ${cgroup_version} ${job_id}"
    def fqdn = result_fqdn.trim()
    echo "[${cgroup_version}]: vm fqdn is ${fqdn}"
    addSlave(fqdn,slave_name)
    waitUntilOnline(slave_name)
    echo "[${cgroup_version}]: successfully add salve [${slave_name}] [${fqdn}]"
    return fqdn
}

def addLabel(String label, String slavePattern) {
    for (slave in jenkins.model.Jenkins.instance.slaves) {
        oldLabelName = slave.getLabelString()

        if (oldLabelName.contains(slavePattern)) {
            newLabelName = oldLabelName + " " + label
            slave.setLabelString(newLabelName)
        }
    }
}

def removeLabel(String label, String slavePattern) {
    for (slave in jenkins.model.Jenkins.instance.slaves) {
        oldLabelName = slave.getLabelString()

        if (oldLabelName.contains(slavePattern)) {
            newLabelName = oldLabelName.replace(label, "")
            slave.setLabelString(newLabelName)
        }
    }
}
