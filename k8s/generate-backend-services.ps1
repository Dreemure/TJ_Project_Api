$ErrorActionPreference = 'Stop'

# 逻辑服务名同时用作 Nacos application name 和 Kubernetes Service name。
# 启动阶段需给 Spring、gRPC、MQ 和 PowerJob worker 一并预留内存。
$apps = @(
    @{ Name = 'auth-service';      Image = 'tj/tj-auth:dev';      Http = 10011; Grpc = 11011; Memory = 576 },
    @{ Name = 'user-service';      Image = 'tj/tj-user:dev';      Http = 10012; Grpc = 11012; Memory = 640 },
    @{ Name = 'course-service';    Image = 'tj/tj-course:dev';    Http = 10013; Grpc = 11013; Memory = 640 },
    @{ Name = 'data-service';      Image = 'tj/tj-data:dev';      Http = 10014; Grpc = 11014; Memory = 576 },
    @{ Name = 'exam-service';      Image = 'tj/tj-exam:dev';      Http = 10015; Grpc = 11015; Memory = 576 },
    @{ Name = 'learning-service';  Image = 'tj/tj-learning:dev';  Http = 10016; Grpc = 11016; Memory = 640 },
    @{ Name = 'media-service';     Image = 'tj/tj-media:dev';     Http = 10017; Grpc = 11017; Memory = 640 },
    @{ Name = 'message-service';   Image = 'tj/tj-message:dev';   Http = 10018; Grpc = 11018; Memory = 576 },
    @{ Name = 'pay-service';       Image = 'tj/tj-pay:dev';       Http = 10019; Grpc = 11019; Memory = 448 },
    @{ Name = 'trade-service';     Image = 'tj/tj-trade:dev';     Http = 10020; Grpc = 11020; Memory = 640 },
    @{ Name = 'search-service';    Image = 'tj/tj-search:dev';    Http = 10021; Grpc = 11021; Memory = 640 },
    @{ Name = 'remark-service';    Image = 'tj/tj-remark:dev';    Http = 10022; Grpc = 11022; Memory = 576 },
    @{ Name = 'promotion-service'; Image = 'tj/tj-promotion:dev'; Http = 10023; Grpc = 11023; Memory = 640 }
)

$documents = foreach ($app in $apps) {
    $requestMemory = [math]::Max(192, [math]::Floor($app.Memory / 2))
    $dbService = $app.Name -replace '-service$', ''
    $dbUpper = $dbService.ToUpperInvariant()
    $dbUser = "tj_$dbService"
    $dbPasswordKey = "TJ_${dbUpper}_DB_PASSWORD"
    $replicas = 1
    $extraEnvFrom = ''
    $extraEnv = ''
    $extraMounts = ''
    $extraVolumes = ''

    if ($dbService -eq 'pay') {
        $replicas = 0
        $extraEnvFrom = @"

            - secretRef:
                name: tj-pay-secret
                optional: true
"@
    }

    if ($dbService -eq 'auth') {
        $extraEnv = @"

            - name: TJ_JWT_PRIVATE_KEY
              value: file:/run/secrets/gateway-private-key/private_key.pem
            - name: TJ_JWT_PUBLIC_KEY
              value: file:/run/secrets/gateway-private-key/public_key.pem
"@
        $extraMounts = @"

            - name: gateway-signing-key
              mountPath: /run/secrets/gateway-private-key
              readOnly: true
"@
        $extraVolumes = @"

        - name: gateway-signing-key
          secret:
            secretName: gateway-signing-key
            defaultMode: 0440
"@
    }

    if ($dbService -eq 'user') {
        $extraEnv = @"

            - name: TJ_USER_DEMO_ADMIN_ENABLED
              value: "false"
            - name: TJ_USER_DEMO_STUDENT_ENABLED
              value: "false"
            - name: TJ_USER_BOOTSTRAP_ADMIN_PHONE
              valueFrom:
                secretKeyRef:
                  name: tj-bootstrap-admin
                  key: TJ_USER_BOOTSTRAP_ADMIN_PHONE
                  optional: true
            - name: TJ_USER_BOOTSTRAP_ADMIN_PASSWORD
              valueFrom:
                secretKeyRef:
                  name: tj-bootstrap-admin
                  key: TJ_USER_BOOTSTRAP_ADMIN_PASSWORD
                  optional: true
"@
    }

@"
apiVersion: apps/v1
kind: Deployment
metadata:
  name: $($app.Name)
  labels:
    app.kubernetes.io/name: $($app.Name)
    app.kubernetes.io/part-of: tj
spec:
  replicas: $replicas
  revisionHistoryLimit: 3
  minReadySeconds: 5
  strategy:
    type: RollingUpdate
    rollingUpdate:
      maxUnavailable: 0
      maxSurge: 1
  selector:
    matchLabels:
      app.kubernetes.io/name: $($app.Name)
  template:
    metadata:
      labels:
        app.kubernetes.io/name: $($app.Name)
        app.kubernetes.io/part-of: tj
    spec:
      automountServiceAccountToken: false
      securityContext:
        seccompProfile:
          type: RuntimeDefault
        runAsNonRoot: true
        runAsUser: 10001
        runAsGroup: 10001
        fsGroup: 10001
      terminationGracePeriodSeconds: 45
      containers:
        - name: $($app.Name)
          image: $($app.Image)
          imagePullPolicy: IfNotPresent
          securityContext:
            allowPrivilegeEscalation: false
            capabilities:
              drop: ["ALL"]
          ports:
            - name: http
              containerPort: $($app.Http)
            - name: grpc
              containerPort: $($app.Grpc)
            - name: health
              containerPort: 9001
          envFrom:
            - configMapRef:
                name: tj-common-config
            - secretRef:
                name: tj-runtime-secret
            - secretRef:
                name: tj-security-secret$extraEnvFrom
          env:
            - name: MANAGEMENT_SERVER_PORT
              value: "9001"
            - name: MANAGEMENT_SERVER_SSL_ENABLED
              value: "false"
            - name: MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED
              value: "true"
            - name: MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE
              value: health
            - name: JDK_JAVA_OPTIONS
              value: -Duser.home=/app/logs
            - name: TJ_MYSQL_USERNAME
              value: $dbUser
            - name: TJ_MYSQL_PASSWORD
              valueFrom:
                secretKeyRef:
                  name: tj-db-service-secrets
                  key: $dbPasswordKey$extraEnv
          resources:
            requests:
              cpu: 100m
              memory: ${requestMemory}Mi
            limits:
              memory: $($app.Memory)Mi
          startupProbe:
            httpGet:
              path: /actuator/health/liveness
              port: health
            periodSeconds: 5
            timeoutSeconds: 3
            failureThreshold: 45
          readinessProbe:
            httpGet:
              path: /actuator/health/readiness
              port: health
            periodSeconds: 10
            timeoutSeconds: 3
            failureThreshold: 3
          livenessProbe:
            httpGet:
              path: /actuator/health/liveness
              port: health
            periodSeconds: 20
            timeoutSeconds: 3
            failureThreshold: 3
          lifecycle:
            preStop:
              exec:
                command: ["sh", "-c", "sleep 10"]
          volumeMounts:
            - name: logs
              mountPath: /app/logs
            - name: tls
              mountPath: /app/keys
              readOnly: true$extraMounts
      volumes:
        - name: logs
          emptyDir: {}
        - name: tls
          secret:
            secretName: tj-tls-$($app.Name)
            defaultMode: 0440$extraVolumes
---
apiVersion: v1
kind: Service
metadata:
  name: $($app.Name)
  labels:
    app.kubernetes.io/name: $($app.Name)
    app.kubernetes.io/part-of: tj
spec:
  type: ClusterIP
  selector:
    app.kubernetes.io/name: $($app.Name)
  ports:
    - name: http
      port: $($app.Http)
      targetPort: http
    - name: grpc
      port: $($app.Grpc)
      targetPort: grpc
"@
}

$outputPath = Join-Path $PSScriptRoot 'apps/backend-services.yaml'
$content = (($documents -join "`n---`n") + "`n") -replace "`r`n", "`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
