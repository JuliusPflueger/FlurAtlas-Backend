import { defineRailway, project, service } from 'railway/iac';

export const partial = 'fluratlas-backend';

export default defineRailway(() => project('FlurAtlas', {
  variables: { managed: false },
  resources: [service('fluratlas-backend', {
    build: { builder: 'DOCKERFILE' },
    healthcheck: '/actuator/health',
    healthcheckTimeout: 90
  })]
}));
