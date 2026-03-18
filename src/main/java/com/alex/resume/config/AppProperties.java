package com.alex.resume.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String resumeDir;
    private String outputDir;
    private String configPath;
    private String schoolRankingPath;
    private boolean cli;
    private String jdFile;
    private String jdText;

    public String getResumeDir() {
        return resumeDir;
    }

    public void setResumeDir(String resumeDir) {
        this.resumeDir = resumeDir;
    }

    public String getOutputDir() {
        return outputDir;
    }

    public void setOutputDir(String outputDir) {
        this.outputDir = outputDir;
    }

    public String getConfigPath() {
        return configPath;
    }

    public void setConfigPath(String configPath) {
        this.configPath = configPath;
    }

    public String getSchoolRankingPath() {
        return schoolRankingPath;
    }

    public void setSchoolRankingPath(String schoolRankingPath) {
        this.schoolRankingPath = schoolRankingPath;
    }

    public boolean isCli() {
        return cli;
    }

    public void setCli(boolean cli) {
        this.cli = cli;
    }

    public String getJdFile() {
        return jdFile;
    }

    public void setJdFile(String jdFile) {
        this.jdFile = jdFile;
    }

    public String getJdText() {
        return jdText;
    }

    public void setJdText(String jdText) {
        this.jdText = jdText;
    }
}
