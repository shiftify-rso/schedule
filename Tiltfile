# schedule in kind. Loaded by infra/Tiltfile when SERVICES includes schedule.
load('../../infra/tilt/service_db.Tiltfile', 'service_db')

rest = service_db('schedule', helm('chart', name='schedule', namespace='shiftify-dev', values=['chart/values-dev.yaml']), events=False)
k8s_yaml(rest)

local_resource('schedule-jar', 'bash ./gradlew bootJar && mkdir -p tilt-artifact && cp build/libs/schedule-0.1.0-SNAPSHOT.jar tilt-artifact/schedule.jar',
               deps=['build.gradle.kts', 'settings.gradle.kts', 'gradle', 'gradlew', 'src/main'],
               labels=['schedule'], allow_parallel=True)
docker_build('shiftify/schedule', '.')

k8s_resource('schedule', labels=['schedule'],
             resource_deps=['schedule-jar', 'schedule-db-ready', 'rules', 'realm-shiftify-dev', 'gateway'],
             objects=['schedule:httproute:shiftify-dev', 'schedule-jwt:securitypolicy:shiftify-dev'])
