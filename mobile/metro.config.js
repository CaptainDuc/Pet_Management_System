const path = require('path');
const { getDefaultConfig } = require('expo/metro-config');

const config = getDefaultConfig(__dirname);
config.watchFolders.push(path.resolve(__dirname, '../web/src/components'), path.resolve(__dirname, '../web/src/utils'));
// Helpers injected by Metro in shared web utilities live in the Expo app.
config.resolver.extraNodeModules = {
  ...config.resolver.extraNodeModules,
  '@babel/runtime': path.resolve(__dirname, 'node_modules/@babel/runtime'),
};
module.exports = config;
