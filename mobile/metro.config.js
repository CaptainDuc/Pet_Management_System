const path = require('path');
const { getDefaultConfig } = require('expo/metro-config');

const config = getDefaultConfig(__dirname);
// The booking catalog and slot grouping are shared with the web booking form.
config.watchFolders.push(path.resolve(__dirname, '../web/src/components'));
module.exports = config;
