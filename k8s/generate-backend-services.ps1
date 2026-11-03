$ErrorActionPreference = 'Stop'

# 逻辑服务名同时用作 Nacos application name 和 Kubernetes Service name，
# 因此 Spring Cloud Gateway 的 lb://user-service 等路由不需要修改。
$apps = @(
    @{ Name = 'auth-service';      Image = 'tj/tj-auth:dev';      Http = 10011; Grpc = 11011; Memory = 576 },
    @{ Name = 'user-service';      Image = 'tj/tj-user:dev';      Http = 10012; Grpc = 11012; Memory = 512 },
    @{ Name = 'course-service';    Image = 'tj/tj-course:dev';    Http = 10013; Grpc = 11013; Memory = 640 },
    @{ Name = 'data-service';      Image = 'tj/tj-data:dev';      Http = 10014; Grpc = 11014; Memory = 384 },
    @{ Name = 'exam-service';      Image = 'tj/tj-exam:dev';      Http = 10015; Grpc = 11015; Memory = 576 },
    @{ Name = 'learning-service';  Image = 'tj/tj-learning:dev';  Http = 10016; Grpc = 11016; Memory = 640 },
    @{ Name = 'media-service';     Image = 'tj/tj-media:dev';     Http = 10017; Grpc = 11017; Memory = 384 },
    @{ Name = 'message-service';   Image = 'tj/tj-message:dev';   Http = 10018; Grpc = 11018; Memory = 384 },
    @{ Name = 'pay-service';       Image = 'tj/tj-pay:dev';       Http = 10019; Grpc = 11019; Memory = 448 },
    @{ Name = 'trade-service';     Image = 'tj/tj-trade:dev';     Http = 10020; Grpc = 11020; Memory = 640 },
    @{ Name = 'search-service';    Image = 'tj/tj-search:dev';    Http = 10021; Grpc = 11021; Memory = 640 },
    @{ Name = 'remark-service';    Image = 'tj/tj-remark:dev';    Http = 10022; Grpc = 11022; Memory = 384 },
    @{ Name = 'promotion-service'; Image = 'tj/tj-promotion:dev'; Http = 10023; Grpc = 11023; Memory = 448 }
)

$documents = foreach ($app in $apps) {
    $requestMemory = [math]::Max(192, [math]::Floor($app.Memory / 2))
    $dbService = $app.Name -replace '-service$', ''
    $dbUpper = $dbService.ToUpperInvariant()
    $dbUser = "tj_$dbService"
    $dbPasswordKey = "TJ_${dbUpper}_DB_PASSWORD"
@"
apiVersion: apps/v1
kind: Deployment
metadata:
  name: $($app.Name)
  labels:
    app.kubernetes.io/name: $($app.Name)
    app.kubernetes.io/part-of: tj
spec:
  replicas: 1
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
      terminationGracePeriodSeconds: 45
      containers:
        - name: $($app.Name)
          image: $($app.Image)
          imagePullPolicy: Never
          ports:
            - name: http
              containerPort: $($app.Http)
            - name: grpc
              containerPort: $($app.Grpc)
          envFrom:
            - configMapRef:
                name: tj-common-config
            - secretRef:
                name: tj-runtime-secret
            - secretRef:
                name: tj-security-secret
          env:
            - name: TJ_MYSQL_USERNAME
              value: $dbUser
            - name: TJ_MYSQL_PASSWORD
              valueFrom:
                secretKeyRef:
                  name: tj-db-service-secrets
                  key: $dbPasswordKey
          resources:
            requests:
              cpu: 100m
              memory: ${requestMemory}Mi
            limits:
              memory: $($app.Memory)Mi
          startupProbe:
            tcpSocket:
              port: http
            periodSeconds: 5
            timeoutSeconds: 3
            failureThreshold: 45
          readinessProbe:
            tcpSocket:
              port: http
            periodSeconds: 10
            timeoutSeconds: 3
            failureThreshold: 3
          livenessProbe:
            tcpSocket:
              port: http
            periodSeconds: 20
            timeoutSeconds: 3
            failureThreshold: 3
          lifecycle:
            preStop:
              exec:
                command: ["sh", "-c", "sleep 10"]
          volumeMounts:
            - name: logs
              mountPath: /logs
            - name: tls
              mountPath: /app/keys
              readOnly: true
      volumes:
        - name: logs
          emptyDir: {}
        - name: tls
          secret:
            secretName: tj-tls-$($app.Name)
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
$content = ($documents -join "`n---`n") + "`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
