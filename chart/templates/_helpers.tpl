{{- define "schedule.labels" -}}
{{ include "schedule.selectorLabels" . }}
app.kubernetes.io/part-of: shiftify
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version }}
{{- end }}

{{/* component: the database Jobs (charts/service-db) are also named schedule */}}
{{- define "schedule.selectorLabels" -}}
app.kubernetes.io/name: schedule
app.kubernetes.io/component: api
{{- end }}

{{- define "schedule.image" -}}
{{- if .Values.image.digest -}}
{{ .Values.image.repository }}@{{ .Values.image.digest }}
{{- else -}}
{{ .Values.image.repository }}:{{ .Values.image.tag | default .Chart.AppVersion }}
{{- end -}}
{{- end }}
