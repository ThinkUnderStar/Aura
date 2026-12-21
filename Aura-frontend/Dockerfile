# 多阶段构建：Node 构建 Vue 产物，Nginx 托管静态文件并代理 /aura/** 到后端。
# 后端代码无需改动；只需保证后端可从容器网络访问，并通过 BACKEND_UPSTREAM 指定地址。

FROM node:20-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.27-alpine

# 默认指向 docker-compose 中的后端服务名；运行时可覆盖：
#   docker run -e BACKEND_UPSTREAM=host.docker.internal:8001 ...
ENV BACKEND_UPSTREAM=aura-backend-server:8001

COPY nginx/aura.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80
