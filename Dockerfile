FROM registry.cn-hangzhou.aliyuncs.com/keeson/jdk:8u202
COPY ./target/*.jar /tmp/app.jar
RUN mkdir /log
CMD java -Dfile.encoding=utf-8 -jar /tmp/app.jar